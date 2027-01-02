package com.xbank.opf.party.infrastructure.bdd;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.PLUGIN_PROPERTY_NAME;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectFile;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectFile("../../opf/opf_payment_initiation_consent_binding_followup_18.feature")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "com.xbank.opf.party.infrastructure.bdd")
@ConfigurationParameter(
        key = PLUGIN_PROPERTY_NAME,
        value = "pretty, junit:target/surefire-reports/TEST-cucumber-opf-155-payment-consent-input-validation.xml")
public class Opf155PaymentConsentInputValidationCucumberRunnerTest {
}
