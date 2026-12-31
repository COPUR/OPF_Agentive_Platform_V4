package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Pure domain verifier enforcing OPF-61 (OPF-18.13) Java 25 LTS multi-stage, digest-pinned,
 * non-root, Twelve-Factor Dockerfile and .dockerignore invariants.
 */
public final class JavaDockerfilePolicyVerifier {

    private static final Pattern FROM_PATTERN = Pattern.compile(
            "^\\s*FROM\\s+(?:--platform=\\S+\\s+)?(\\S+)(?:\\s+AS\\s+\\S+)?\\s*$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SHA256_DIGEST_PATTERN = Pattern.compile("@sha256:[0-9a-f]{64}$");
    private static final Pattern JAVA25_TAG_PATTERN = Pattern.compile("(?::25(?:[-@]|$)|-25(?:-|$))");
    private static final Pattern USER_PATTERN = Pattern.compile("^\\s*USER\\s+(\\S+)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SIGTERM_PATTERN = Pattern.compile("^\\s*STOPSIGNAL\\s+SIGTERM\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEALTHCHECK_PATTERN = Pattern.compile("^\\s*HEALTHCHECK\\s+(?!NONE\\b).+", Pattern.CASE_INSENSITIVE);
    private static final Pattern RUNTIME_CMD_PATTERN = Pattern.compile("^\\s*(?:ENTRYPOINT|CMD)\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern BUILD_TOOL_PATTERN = Pattern.compile("\\b(?:mvn|gradle|npm\\s+install|pip\\s+install)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMBEDDED_SECRET_PATTERN = Pattern.compile(
            "^\\s*(?:ENV|ARG)\\s+[A-Z0-9_]*(?:SECRET|PASSWORD|PASSWD|TOKEN|API_KEY|PRIVATE_KEY)[A-Z0-9_]*\\s*[=\\s]\\s*[^\\s$#]+",
            Pattern.CASE_INSENSITIVE
    );
    private static final List<String> REQUIRED_DOCKERIGNORE_ENTRIES = List.of(".git", "target", ".env", "*.key", "*.pem");

    private JavaDockerfilePolicyVerifier() {
    }

    public static JavaDockerfilePolicyReport verify(String serviceName, String dockerfile, String dockerignore) {
        if (dockerfile == null || dockerfile.isBlank()) {
            throw new JavaDockerfilePolicyException("EMPTY_DOCKERFILE", serviceName + ": Dockerfile content is blank");
        }
        if (dockerignore == null || dockerignore.isBlank()) {
            throw new JavaDockerfilePolicyException("EMPTY_DOCKERIGNORE", serviceName + ": .dockerignore content is blank");
        }

        List<String> lines = dockerfile.lines().toList();
        int stageCount = 0;
        String lastUser = null;
        boolean hasSigterm = false;
        boolean hasHealthcheck = false;

        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }

            Matcher fromMatcher = FROM_PATTERN.matcher(trimmed);
            if (fromMatcher.matches()) {
                stageCount++;
                validateBaseImage(serviceName, fromMatcher.group(1));
                continue;
            }

            Matcher userMatcher = USER_PATTERN.matcher(trimmed);
            if (userMatcher.matches()) {
                lastUser = userMatcher.group(1);
                continue;
            }

            if (SIGTERM_PATTERN.matcher(trimmed).matches()) {
                hasSigterm = true;
                continue;
            }

            if (HEALTHCHECK_PATTERN.matcher(trimmed).matches()) {
                hasHealthcheck = true;
                continue;
            }

            Matcher runtimeMatcher = RUNTIME_CMD_PATTERN.matcher(trimmed);
            if (runtimeMatcher.matches() && BUILD_TOOL_PATTERN.matcher(runtimeMatcher.group(1)).find()) {
                throw new JavaDockerfilePolicyException(
                        "BUILD_TOOL_IN_ENTRYPOINT",
                        serviceName + ": runtime ENTRYPOINT/CMD must not invoke build tools"
                );
            }

            if (EMBEDDED_SECRET_PATTERN.matcher(trimmed).find()) {
                throw new JavaDockerfilePolicyException(
                        "EMBEDDED_SECRET_DETECTED",
                        serviceName + ": hardcoded secret/credential detected in Dockerfile"
                );
            }
        }

        if (stageCount < 2) {
            throw new JavaDockerfilePolicyException(
                    "MISSING_MULTI_STAGE",
                    serviceName + ": Dockerfile must use at least two stages (builder and runtime)"
            );
        }
        if (lastUser == null) {
            throw new JavaDockerfilePolicyException(
                    "MISSING_NON_ROOT_USER",
                    serviceName + ": Dockerfile must declare a non-root USER directive"
            );
        }
        String normalizedUser = lastUser.toLowerCase(Locale.ROOT);
        if ("root".equals(normalizedUser) || "0".equals(normalizedUser) || normalizedUser.startsWith("0:") || normalizedUser.startsWith("root:")) {
            throw new JavaDockerfilePolicyException(
                    "ROOT_USER_FORBIDDEN",
                    serviceName + ": Dockerfile runtime USER must not be root or UID 0"
            );
        }
        if (!hasSigterm) {
            throw new JavaDockerfilePolicyException(
                    "MISSING_SIGTERM",
                    serviceName + ": Dockerfile must declare STOPSIGNAL SIGTERM"
            );
        }
        if (!hasHealthcheck) {
            throw new JavaDockerfilePolicyException(
                    "MISSING_HEALTHCHECK",
                    serviceName + ": Dockerfile must declare a HEALTHCHECK instruction"
            );
        }

        Set<String> ignoreEntries = dockerignore.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .collect(Collectors.toSet());
        for (String required : REQUIRED_DOCKERIGNORE_ENTRIES) {
            if (!ignoreEntries.contains(required)) {
                throw new JavaDockerfilePolicyException(
                        "INCOMPLETE_DOCKERIGNORE",
                        serviceName + ": .dockerignore missing required entry " + required
                );
            }
        }

        String digest = digestHex(serviceName + "\n" + dockerfile + "\n---\n" + dockerignore, "SHA-256");
        return new JavaDockerfilePolicyReport(serviceName, true, true, true, true, true, true, digest);
    }

    private static void validateBaseImage(String serviceName, String imageRef) {
        String lower = imageRef.toLowerCase(Locale.ROOT);
        if (lower.contains(":latest")) {
            throw new JavaDockerfilePolicyException(
                    "LATEST_TAG_FORBIDDEN",
                    serviceName + ": base image must not use mutable :latest tag: " + imageRef
            );
        }
        if (!SHA256_DIGEST_PATTERN.matcher(lower).find()) {
            throw new JavaDockerfilePolicyException(
                    "UNPINNED_BASE_IMAGE",
                    serviceName + ": base image must be pinned by @sha256:<64-hex> digest: " + imageRef
            );
        }
        if (!JAVA25_TAG_PATTERN.matcher(lower).find()) {
            throw new JavaDockerfilePolicyException(
                    "NON_JAVA25_BASE_IMAGE",
                    serviceName + ": base image must pin Java 25 LTS tag: " + imageRef
            );
        }
    }

    static String digestHex(String input, String algorithm) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Unsupported digest algorithm: " + algorithm, ex);
        }
    }
}
