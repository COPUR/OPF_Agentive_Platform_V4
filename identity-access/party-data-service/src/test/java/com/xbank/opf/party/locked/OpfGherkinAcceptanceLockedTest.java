package com.xbank.opf.party.locked;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class OpfGherkinAcceptanceLockedTest {

    private static final Map<String, String> REQUIRED_JOURNEY_MVP_TAGS = Map.of(
            "@OF-J1", "@mvp",
            "@OF-J2-REVOKE", "@mvp2",
            "@OF-J2", "@mvp3",
            "@OF-J3", "@mvp3",
            "@OF-J4", "@mvp3",
            "@OF-J5", "@mvp3",
            "@OF-21", "@mvp3",
            "@OF-04", "@mvp3",
            "@OF-DASH-UI", "@mvp3"
    );

    private static final List<String> EXISTING_JUNIT_JOURNEYS = List.of(
            "OfJ1AgentOnboardingJourneyTest.java",
            "OfJ2RevokeJourneyTest.java",
            "OfJ2VrpBillsJourneyTest.java",
            "OfJ3PayrollBatchJourneyTest.java",
            "OfJ4InsuranceJourneyTest.java",
            "OfJ5FxRemittanceJourneyTest.java",
            "Of21SignedWebhooksJourneyTest.java",
            "Of04TrustFrameworkDcrJourneyTest.java",
            "Opf36DashboardTelemetryJourneyTest.java"
    );

    @Test
    void gherkinFeaturesCoverAllNineMvp3ManifestJourneysWithCumulativeTags() throws IOException {
        Path root = locateRepoRoot();
        List<Path> featureFiles = collectFeatureFiles(root);
        assertFalse(featureFiles.isEmpty(), "No Gherkin .feature files found in OPF repository");

        boolean hasMappedFeature = featureFiles.stream()
                .anyMatch(p -> p.getFileName().toString().equals("25_opf_gherkin_acceptance_journeys.feature"));
        assertTrue(
                hasMappedFeature,
                "Missing required mapped feature file 25_opf_gherkin_acceptance_journeys.feature");

        List<ParsedScenario> scenarios = new ArrayList<>();
        for (Path feat : featureFiles) {
            scenarios.addAll(parseFeatureScenarios(feat));
        }
        assertTrue(
                scenarios.size() >= REQUIRED_JOURNEY_MVP_TAGS.size(),
                "Expected at least 9 Gherkin scenarios (one per MVP-3 manifest journey), found " + scenarios.size());

        Map<String, List<ParsedScenario>> byJourney = new HashMap<>();
        for (ParsedScenario sc : scenarios) {
            assertFalse(
                    sc.tags.contains("@skip")
                            || sc.tags.contains("@ignore")
                            || sc.tags.contains("@disabled")
                            || sc.tags.contains("@wip"),
                    "Gherkin scenario must not carry skip/ignore/disabled/wip tag: " + sc.name);
            assertTrue(
                    sc.hasGiven && sc.hasWhen && sc.hasThen,
                    "Gherkin scenario must have Given, When, and Then steps: " + sc.name);
            for (String journeyTag : REQUIRED_JOURNEY_MVP_TAGS.keySet()) {
                if (sc.tags.contains(journeyTag)) {
                    byJourney.computeIfAbsent(journeyTag, k -> new ArrayList<>()).add(sc);
                }
            }
        }

        for (Map.Entry<String, String> entry : REQUIRED_JOURNEY_MVP_TAGS.entrySet()) {
            String journeyTag = entry.getKey();
            String requiredMvpTag = entry.getValue();
            List<ParsedScenario> matched = byJourney.getOrDefault(journeyTag, List.of());
            assertFalse(matched.isEmpty(), "Missing Gherkin scenario for MVP-3 manifest journey " + journeyTag);
            boolean hasRequiredMvp = matched.stream().anyMatch(s -> s.tags.contains(requiredMvpTag));
            assertTrue(
                    hasRequiredMvp,
                    "Journey " + journeyTag + " scenario must carry cumulative tag " + requiredMvpTag);
        }
    }

    @Test
    void partyDataServicePomDeclaresCucumberJvmAndLoadsRuntime() throws IOException {
        Path root = locateRepoRoot();
        Path pomPath = root.resolve("identity-access").resolve("party-data-service").resolve("pom.xml");
        String pom = Files.readString(pomPath, StandardCharsets.UTF_8)
                .replaceAll("(?s)<!--.*?-->", "");

        assertTrue(
                pom.contains("cucumber-java"),
                "party-data-service pom.xml must declare io.cucumber:cucumber-java");
        assertTrue(
                pom.contains("cucumber-junit-platform-engine") || pom.contains("cucumber-spring"),
                "party-data-service pom.xml must declare cucumber-junit-platform-engine or cucumber-spring");

        try {
            Class.forName("io.cucumber.core.cli.Main");
        } catch (ClassNotFoundException ex) {
            fail("Cucumber JVM runtime (io.cucumber.core.cli.Main) is not on the test classpath");
        }
    }

    @Test
    void cucumberRunnerAndStepDefinitionsExistAndExistingJunitJourneysStay() throws IOException {
        Path root = locateRepoRoot();
        Path journeyDir = root.resolve("identity-access").resolve("party-data-service")
                .resolve("src").resolve("test").resolve("java")
                .resolve("com").resolve("xbank").resolve("opf").resolve("party")
                .resolve("infrastructure").resolve("journey");

        for (String existing : EXISTING_JUNIT_JOURNEYS) {
            Path jf = journeyDir.resolve(existing);
            assertTrue(Files.isRegularFile(jf), "Existing JUnit journey test must stay: " + existing);
            String body = stripJavaComments(Files.readString(jf, StandardCharsets.UTF_8));
            assertTrue(body.contains("@Test"), existing + " must retain executable @Test methods");
            assertFalse(
                    body.contains("@Disabled") || body.contains("@Ignore"),
                    existing + " must not be disabled or ignored");
        }

        Path testJavaDir = root.resolve("identity-access").resolve("party-data-service")
                .resolve("src").resolve("test").resolve("java");
        boolean foundCucumberRunner = false;
        List<Pattern> stepPatterns = new ArrayList<>();

        try (Stream<Path> walk = Files.walk(testJavaDir)) {
            List<Path> files = walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.getParent().getFileName().toString().equals("locked"))
                    .toList();
            for (Path jf : files) {
                String clean = stripJavaComments(Files.readString(jf, StandardCharsets.UTF_8));
                boolean isRunner = (clean.contains("@IncludeEngines") && clean.contains("\"cucumber\""))
                        || clean.contains("io.cucumber.core.cli.Main")
                        || (clean.contains("EngineFilter.includeEngines") && clean.contains("\"cucumber\""));
                if (isRunner) {
                    assertFalse(clean.contains("--dry-run"), "Cucumber runner must not use --dry-run");
                    foundCucumberRunner = true;
                }
                if (clean.contains("io.cucumber.java.en.")) {
                    assertFalse(
                            clean.contains("PendingException")
                                    || clean.contains("Assumptions.assume")
                                    || clean.contains("@Disabled"),
                            jf.getFileName() + " must not skip or leave steps pending");
                    stepPatterns.addAll(extractCucumberStepPatterns(clean));
                }
            }
        }

        assertTrue(foundCucumberRunner, "Missing Cucumber runner class in party-data-service test sources");
        assertTrue(
                stepPatterns.size() >= 9,
                "Expected at least 9 Cucumber step definitions, found " + stepPatterns.size());

        List<Path> featureFiles = collectFeatureFiles(root);
        assertFalse(featureFiles.isEmpty(), "Expected OPF .feature files to match against step definitions");
        List<String> unmatched = new ArrayList<>();
        for (Path feat : featureFiles) {
            for (ParsedScenario sc : parseFeatureScenarios(feat)) {
                for (String step : sc.steps) {
                    if (!matchesAnyPattern(step, stepPatterns)) {
                        unmatched.add(feat.getFileName() + " :: " + step);
                    }
                }
            }
        }
        assertTrue(unmatched.isEmpty(), "Unimplemented OPF Gherkin steps: " + unmatched);
    }

    @Test
    void ciWorkflowAndManifestVerifierExecuteAndEnforceCucumberScenarios() throws IOException {
        Path root = locateRepoRoot();
        String ciActive = extractActiveYamlLines(
                Files.readString(root.resolve(".github").resolve("workflows").resolve("opf-devsecops-v4.yml"),
                        StandardCharsets.UTF_8));
        String verifier = Files.readString(
                root.resolve("scripts").resolve("verify_cumulative_manifest.py"), StandardCharsets.UTF_8);

        assertFalse(ciActive.contains("--dry-run"), "opf-devsecops-v4.yml must not run Cucumber in dry-run mode");
        String combined = ciActive + "\n" + verifier;
        assertTrue(
                combined.contains("cucumber") || combined.contains(".feature"),
                "CI workflow and verify_cumulative_manifest.py must execute and verify Cucumber Gherkin scenarios");
        assertTrue(
                verifier.contains(".feature") && (verifier.contains("cucumber") || verifier.contains("gherkin")),
                "verify_cumulative_manifest.py must validate Gherkin feature entries and Cucumber execution results");
    }

    @Test
    void mvp3ManifestListsGherkinJourneyScenariosAndLockedTestWhileKeepingInheritedEntries() throws IOException {
        Path root = locateRepoRoot();
        String manifest = Files.readString(
                root.resolve("regression").resolve("MVP-3.manifest"), StandardCharsets.UTF_8);

        assertFalse(
                manifest.contains("| FAIL") || manifest.contains("| SKIP"),
                "MVP-3.manifest must not contain FAIL or SKIP entries");

        for (String existing : EXISTING_JUNIT_JOURNEYS) {
            String classSimple = existing.replace(".java", "");
            assertTrue(
                    manifest.contains(classSimple + "#"),
                    "MVP-3.manifest must preserve existing JUnit journey entry for " + classSimple);
        }

        List<String> passLines = manifest.lines()
                .map(String::trim)
                .filter(l -> !l.isEmpty() && !l.startsWith("#") && l.endsWith("| PASS"))
                .toList();

        List<String> gherkinLines = passLines.stream()
                .filter(l -> l.contains(".feature"))
                .toList();
        assertTrue(
                gherkinLines.size() >= REQUIRED_JOURNEY_MVP_TAGS.size(),
                "MVP-3.manifest must include PASS entries for all 9 Gherkin journey scenarios, found "
                        + gherkinLines.size());

        for (String journeyTag : REQUIRED_JOURNEY_MVP_TAGS.keySet()) {
            boolean present = gherkinLines.stream().anyMatch(l -> l.contains(journeyTag));
            assertTrue(
                    present,
                    "MVP-3.manifest is missing Gherkin PASS entry for journey tag " + journeyTag);
        }

        assertTrue(
                passLines.stream().anyMatch(l -> l.contains("OpfGherkinAcceptanceLockedTest")),
                "MVP-3.manifest must record OpfGherkinAcceptanceLockedTest with PASS");
    }

    private static Path locateRepoRoot() throws IOException {
        Path cur = Path.of("").toAbsolutePath().normalize();
        while (cur != null) {
            if (Files.isRegularFile(cur.resolve("regression").resolve("MVP-3.manifest"))
                    && Files.isRegularFile(cur.resolve("scripts").resolve("verify_cumulative_manifest.py"))
                    && Files.isRegularFile(
                            cur.resolve("identity-access").resolve("party-data-service").resolve("pom.xml"))) {
                return cur;
            }
            cur = cur.getParent();
        }
        throw new IOException("Unable to locate OPF repository root");
    }

    private static List<Path> collectFeatureFiles(Path root) throws IOException {
        List<Path> features = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".feature"))
                    .filter(p -> !p.toString().contains("/target/") && !p.toString().contains("/node_modules/"))
                    .sorted()
                    .forEach(features::add);
        }
        return features;
    }

    private static List<ParsedScenario> parseFeatureScenarios(Path featureFile) throws IOException {
        List<String> lines = Files.readAllLines(featureFile, StandardCharsets.UTF_8);
        List<String> featureTags = new ArrayList<>();
        List<String> pendingTags = new ArrayList<>();
        List<String> bgSteps = new ArrayList<>();
        boolean bgHasGiven = false;
        boolean inBg = false;
        boolean seenFeature = false;

        List<ParsedScenario> list = new ArrayList<>();
        ParsedScenario current = null;

        for (String raw : lines) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.startsWith("@")) {
                Matcher m = Pattern.compile("@[A-Za-z0-9_.:/-]+").matcher(trimmed);
                while (m.find()) {
                    pendingTags.add(m.group());
                }
                continue;
            }
            if (trimmed.startsWith("Feature:")) {
                seenFeature = true;
                featureTags = new ArrayList<>(pendingTags);
                pendingTags.clear();
                continue;
            }
            if (trimmed.startsWith("Background:")) {
                inBg = true;
                current = null;
                pendingTags.clear();
                continue;
            }
            if (seenFeature && (trimmed.startsWith("Scenario:") || trimmed.startsWith("Scenario Outline:"))) {
                inBg = false;
                String name = trimmed.substring(trimmed.indexOf(':') + 1).trim();
                Set<String> tags = new HashSet<>(featureTags);
                tags.addAll(pendingTags);
                pendingTags.clear();
                current = new ParsedScenario(name, tags, new ArrayList<>(bgSteps));
                current.hasGiven = bgHasGiven;
                list.add(current);
                continue;
            }
            if (isStepLine(trimmed)) {
                String stepBody = stripStepKeyword(trimmed);
                if (inBg) {
                    bgSteps.add(stepBody);
                    if (trimmed.startsWith("Given ")) {
                        bgHasGiven = true;
                    }
                } else if (current != null) {
                    current.steps.add(stepBody);
                    if (trimmed.startsWith("Given ")) {
                        current.hasGiven = true;
                    } else if (trimmed.startsWith("When ")) {
                        current.hasWhen = true;
                    } else if (trimmed.startsWith("Then ")) {
                        current.hasThen = true;
                    }
                }
                continue;
            }
            if (!trimmed.startsWith("Examples:") && !trimmed.startsWith("|")) {
                pendingTags.clear();
            }
        }
        return list;
    }

    private static boolean isStepLine(String trimmed) {
        return trimmed.startsWith("Given ")
                || trimmed.startsWith("When ")
                || trimmed.startsWith("Then ")
                || trimmed.startsWith("And ")
                || trimmed.startsWith("But ");
    }

    private static String stripStepKeyword(String trimmed) {
        int idx = trimmed.indexOf(' ');
        return idx > 0 ? trimmed.substring(idx + 1).trim() : trimmed;
    }

    private static List<Pattern> extractCucumberStepPatterns(String javaSource) {
        List<Pattern> patterns = new ArrayList<>();
        Pattern ann = Pattern.compile("@(?:Given|When|Then|And|But)\\s*\\(\\s*\"((?:\\\\.|[^\"\\\\])*)\"\\s*\\)");
        Matcher matcher = ann.matcher(javaSource);
        while (matcher.find()) {
            String raw = matcher.group(1)
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\");
            patterns.add(compileCucumberOrRegex(raw));
        }
        return patterns;
    }

    private static Pattern compileCucumberOrRegex(String expr) {
        if (expr.startsWith("^") || expr.endsWith("$")) {
            return Pattern.compile(expr);
        }
        StringBuilder regex = new StringBuilder("^");
        int i = 0;
        while (i < expr.length()) {
            char ch = expr.charAt(i);
            if (ch == '{') {
                int close = expr.indexOf('}', i);
                if (close > i) {
                    String token = expr.substring(i + 1, close).trim();
                    if ("string".equals(token)) {
                        regex.append("\"[^\"]*\"");
                    } else if ("int".equals(token) || "long".equals(token)) {
                        regex.append("-?\\d+");
                    } else if ("double".equals(token) || "float".equals(token) || "bigdecimal".equals(token)) {
                        regex.append("-?\\d+(?:\\.\\d+)?");
                    } else if ("word".equals(token)) {
                        regex.append("\\S+");
                    } else {
                        regex.append(".+");
                    }
                    i = close + 1;
                    continue;
                }
            }
            if ("\\.^$|?*+()[]".indexOf(ch) >= 0) {
                regex.append('\\').append(ch);
            } else {
                regex.append(ch);
            }
            i += 1;
        }
        regex.append('$');
        return Pattern.compile(regex.toString());
    }

    private static boolean matchesAnyPattern(String stepText, List<Pattern> patterns) {
        for (Pattern pat : patterns) {
            if (pat.matcher(stepText).matches()) {
                return true;
            }
        }
        return false;
    }

    private static String stripJavaComments(String src) {
        String noBlock = src.replaceAll("(?s)/\\*.*?\\*/", "");
        return noBlock.replaceAll("(?m)^\\s*//.*$", "");
    }

    private static String extractActiveYamlLines(String yaml) {
        StringBuilder sb = new StringBuilder();
        for (String line : yaml.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static final class ParsedScenario {
        private final String name;
        private final Set<String> tags;
        private final List<String> steps;
        private boolean hasGiven;
        private boolean hasWhen;
        private boolean hasThen;

        private ParsedScenario(String name, Set<String> tags, List<String> steps) {
            this.name = name;
            this.tags = tags;
            this.steps = steps;
        }
    }
}
