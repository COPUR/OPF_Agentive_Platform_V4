package com.xbank.opf.party.infrastructure.bdd;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.PLUGIN_PROPERTY_NAME;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectFile;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectFile("../../opf/opf_consent_scope_enforcement_followup_17.feature")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "com.xbank.opf.party.infrastructure.bdd")
@ConfigurationParameter(
        key = PLUGIN_PROPERTY_NAME,
        value = "pretty, junit:target/surefire-reports/TEST-cucumber-opf-154-consent-scope-input-validation.xml")
public class Opf154ConsentScopeInputValidationCucumberRunnerTest {
}
