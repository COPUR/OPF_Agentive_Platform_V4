# OPF-80: Gherkin Acceptance Journeys & Cucumber JVM Evidence (`UC-OPF-04`)

- **Card**: `OPF-80` (`UC-OPF-04` / `OPF-FS-BDD-01` / `OPF-F-BDD-01`)
- **Feature File**: [`opf/25_opf_gherkin_acceptance_journeys.feature`](../../opf/25_opf_gherkin_acceptance_journeys.feature)
- **Production Build Change**: Added Cucumber JVM 8.1.0 (`io.cucumber:cucumber-java`, `io.cucumber:cucumber-junit-platform-engine`) and `org.junit.platform:junit-platform-suite` (all `<scope>test</scope>`) to [`identity-access/party-data-service/pom.xml`](../../identity-access/party-data-service/pom.xml) on Java 25 LTS.
- **Executable Runner & Steps**:
  - [`OpfGherkinCucumberRunnerTest.java`](../../identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/bdd/OpfGherkinCucumberRunnerTest.java) (`@Suite`, `@IncludeEngines("cucumber")`, no `--dry-run`)
  - [`OpfGherkinJourneyStepDefinitions.java`](../../identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/bdd/OpfGherkinJourneyStepDefinitions.java) (all 9 MVP-3 journeys: `@OF-J1`..`@OF-DASH-UI` with `@mvp`/`@mvp2`/`@mvp3` cumulative tags)
- **Locked Acceptance Test**: [`OpfGherkinAcceptanceLockedTest.java`](../../identity-access/party-data-service/src/test/java/com/xbank/opf/party/locked/OpfGherkinAcceptanceLockedTest.java) (`chmod 444`, sha256 `63fbe94be2ae2ffb41143148ad31cc84091f519239f12695776c634165338b6f`, 5/5 PASS).
- **Cumulative Regression Manifest**: Updated [`regression/MVP-3.manifest`](../../regression/MVP-3.manifest) and [`scripts/verify_cumulative_manifest.py`](../../scripts/verify_cumulative_manifest.py) (+ [`scripts/test_verify_cumulative_manifest.py`](../../scripts/test_verify_cumulative_manifest.py)) to enforce all 9 Gherkin scenarios and 5 locked test methods with zero skips.
