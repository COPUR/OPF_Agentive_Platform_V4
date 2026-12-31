package com.xbank.opf.party.domain.model;

import com.xbank.opf.party.domain.model.BioPayException.ErrorCategory;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Pure domain verifier enforcing OPF-69 BioPay v2.2-alpha1 draft design note and OpenAPI 3.1 stub invariants,
 * including signed/encrypted payload modelling, biometric-payments role guard, payment rails, and zero biometric fields.
 */
public final class BioPayDraftSpecVerifier {

    private static final List<String> FORBIDDEN_BIOMETRIC_FIELDS = List.of(
            "biometrictemplate",
            "faceembedding",
            "fingerprint",
            "irisscan",
            "rawbiometric",
            "biometricimage"
    );

    private BioPayDraftSpecVerifier() {
    }

    public static BioPayDraftArtifactReport verify(String designNoteMarkdown, String openApiStubYaml) {
        if (designNoteMarkdown == null || designNoteMarkdown.isBlank()) {
            throw new BioPayException("EMPTY_DESIGN_NOTE", ErrorCategory.VALIDATION, "BioPay design note is blank");
        }
        if (openApiStubYaml == null || openApiStubYaml.isBlank()) {
            throw new BioPayException("EMPTY_OPENAPI_STUB", ErrorCategory.VALIDATION, "BioPay OpenAPI stub is blank");
        }

        if (!designNoteMarkdown.contains("v2.2-alpha1") || !openApiStubYaml.contains("upcoming-draft")) {
            throw new BioPayException("MISSING_DRAFT_STATUS", ErrorCategory.VALIDATION,
                    "BioPay artifacts must clearly declare v2.2-alpha1 upcoming-draft status");
        }
        if (!openApiStubYaml.contains("/instrument-query:") || !designNoteMarkdown.contains("POST /instrument-query")) {
            throw new BioPayException("MISSING_INSTRUMENT_QUERY_PATH", ErrorCategory.VALIDATION,
                    "BioPay artifacts must model POST /instrument-query");
        }
        if (!designNoteMarkdown.contains("JWS") || !designNoteMarkdown.contains("JWE")
                || !openApiStubYaml.contains("JWS+JWE")) {
            throw new BioPayException("MISSING_SIGNED_ENCRYPTED_PAYLOAD_SPEC", ErrorCategory.VALIDATION,
                    "BioPay artifacts must model signed (JWS) and encrypted (JWE) payloads");
        }
        for (BioPayPaymentRail rail : BioPayPaymentRail.values()) {
            if (!designNoteMarkdown.contains(rail.name()) || !openApiStubYaml.contains(rail.name())) {
                throw new BioPayException("MISSING_PAYMENT_RAIL_COVERAGE", ErrorCategory.VALIDATION,
                        "BioPay artifacts missing payment rail: " + rail.name());
            }
        }
        if (!designNoteMarkdown.contains("biometric-payments") || !openApiStubYaml.contains("biometric-payments")) {
            throw new BioPayException("MISSING_BIOMETRIC_PAYMENTS_ROLE", ErrorCategory.VALIDATION,
                    "BioPay artifacts must require the biometric-payments BPIP role");
        }
        if (!openApiStubYaml.contains("zero-storage-zero-logging")
                || !designNoteMarkdown.toLowerCase(Locale.ROOT).contains("stored or logged")) {
            throw new BioPayException("MISSING_ZERO_BIOMETRIC_POLICY", ErrorCategory.VALIDATION,
                    "BioPay artifacts must declare zero biometric data storage and logging policy");
        }
        if (containsForbiddenBiometricField(openApiStubYaml)) {
            throw new BioPayException("FORBIDDEN_BIOMETRIC_SCHEMA_FIELD", ErrorCategory.VALIDATION,
                    "BioPay OpenAPI stub must never define raw biometric template/image/embedding schema fields");
        }

        String digest = digestHex(designNoteMarkdown + "\n---\n" + openApiStubYaml, "SHA-256");
        return new BioPayDraftArtifactReport(true, true, true, true, true, digest);
    }

    public static boolean containsForbiddenBiometricField(String content) {
        String lower = content == null ? "" : content.toLowerCase(Locale.ROOT);
        for (String token : FORBIDDEN_BIOMETRIC_FIELDS) {
            if (lower.contains(token)) {
                return true;
            }
        }
        return false;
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
