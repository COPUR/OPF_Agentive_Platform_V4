package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.BioPayInstrumentQueryStubService;
import com.xbank.opf.party.domain.model.BioPayDraftArtifactReport;
import com.xbank.opf.party.domain.model.BioPayDraftSpecVerifier;
import com.xbank.opf.party.domain.model.BioPayException;
import com.xbank.opf.party.domain.model.BioPayInstrumentQueryResult;
import com.xbank.opf.party.domain.model.BioPayPaymentRail;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryBioPayInstrumentQueryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmJwsBioPayCryptoAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

/**
 * Executable Cucumber step definitions for {@code features/backlog/opf_69.feature} (OPF-69).
 */
public class Opf69BioPayDraftStepDefinitions {

    private String designNoteMarkdown;
    private String draftOpenApiYaml;
    private Set<String> bpipRoles;
    private InMemoryBioPayInstrumentQueryAdapter repository;
    private AesGcmJwsBioPayCryptoAdapter crypto;
    private BioPayInstrumentQueryStubService service;

    private BioPayDraftArtifactReport firstArtifactReport;
    private BioPayDraftArtifactReport secondArtifactReport;
    private BioPayInstrumentQueryResult firstQueryResult;
    private BioPayInstrumentQueryResult secondQueryResult;
    private BioPayException roleError;
    private BioPayException biometricDataError;
    private BioPayException conflictError;

    @Given("the UAE BioPay v2.2-alpha1 draft design note, OpenAPI 3.1 stub, and an authorised BPIP with role {string}")
    public void givenBioPayDraftArtifactsAndAuthorisedBpip(String role) throws IOException {
        designNoteMarkdown = Files.readString(resolveRepoFile("docs/architecture/opf-69-biopay-biometric-payments-draft-v4.md"));
        draftOpenApiYaml = Files.readString(resolveRepoFile("docs/api/biopay-v2.2-alpha1-instrument-query-stub-openapi-3.1.yaml"));
        bpipRoles = Set.of(role);
        repository = new InMemoryBioPayInstrumentQueryAdapter();
        crypto = new AesGcmJwsBioPayCryptoAdapter();
        service = new BioPayInstrumentQueryStubService(
                repository, crypto, 50, true, Clock.fixed(Instant.parse("2026-12-31T05:30:00Z"), ZoneOffset.UTC));
    }

    @When("the BioPay draft artifacts are verified and the BPIP submits a signed and encrypted {string} with an ICP identity token")
    public void whenDraftVerifiedAndAuthorisedBpipQueries(String endpoint) {
        assertEquals("POST /instrument-query", endpoint);
        firstArtifactReport = BioPayDraftSpecVerifier.verify(designNoteMarkdown, draftOpenApiYaml);
        String icpTokenJwe = crypto.encryptPayload("{\"iss\":\"icp.gov.ae\",\"subHash\":\"sha256:cust-token-01\",\"assurance\":\"BIOMETRIC_L3\"}");
        String requestJwe = crypto.encryptPayload("{\"merchantId\":\"m-acquirer-01\",\"amount\":\"250.00\",\"currency\":\"AED\"}");
        String sig = crypto.signDetachedPayload(icpTokenJwe + "." + requestJwe);
        firstQueryResult = service.queryInstrument(
                "idem-happy-01", "bpip-client-01", bpipRoles, "m-acquirer-01", icpTokenJwe, requestJwe, sig);
    }

    @Then("the draft contract models signed and encrypted payloads across instant payments, CBDC, and national card rails with zero biometric data stored or logged")
    public void thenDraftContractAndQuerySucceedWithZeroBiometricPersistence() {
        assertNotNull(firstArtifactReport);
        assertTrue(firstArtifactReport.signedAndEncryptedModelled());
        assertTrue(firstArtifactReport.zeroBiometricPolicyVerified());
        assertTrue(firstArtifactReport.allPaymentRailsCovered());
        assertEquals(64, firstArtifactReport.sha256().length());

        assertNotNull(firstQueryResult);
        assertTrue(firstQueryResult.draftStub());
        assertFalse(firstQueryResult.biometricDataStored());
        assertFalse(firstQueryResult.biometricDataLogged());
        assertTrue(firstQueryResult.supportedRails().containsAll(Set.of(
                BioPayPaymentRail.INSTANT_PAYMENTS,
                BioPayPaymentRail.CBDC,
                BioPayPaymentRail.NATIONAL_CARD_SCHEME
        )));
        assertTrue(crypto.verifyDetachedSignature(
                firstQueryResult.encryptedInstrumentPayloadJwe(), firstQueryResult.responseJwsSignature()));
        String decryptedInstrument = crypto.decryptPayload(firstQueryResult.encryptedInstrumentPayloadJwe());
        assertTrue(decryptedInstrument.contains("INSTANT_PAYMENTS"));
        assertTrue(decryptedInstrument.contains("CBDC"));
        assertTrue(decryptedInstrument.contains("NATIONAL_CARD_SCHEME"));
    }

    @Given("a BPIP caller lacking the {string} role and a candidate request containing raw biometric template data")
    public void givenUnauthorisedBpipAndRawBiometricPayload(String missingRole) {
        assertEquals("biometric-payments", missingRole);
        repository = new InMemoryBioPayInstrumentQueryAdapter();
        crypto = new AesGcmJwsBioPayCryptoAdapter();
        service = new BioPayInstrumentQueryStubService(
                repository, crypto, 50, true, Clock.fixed(Instant.parse("2026-12-31T05:30:00Z"), ZoneOffset.UTC));
    }

    @When("{string} evaluates the unauthorised BPIP and the raw biometric payload")
    public void whenEvaluatesUnauthorisedAndRawBiometric(String endpoint) {
        assertEquals("POST /instrument-query", endpoint);
        String icpTokenJwe = crypto.encryptPayload("{\"iss\":\"icp.gov.ae\",\"subHash\":\"sha256:cust-token-02\"}");
        String okReqJwe = crypto.encryptPayload("{\"merchantId\":\"m-02\",\"amount\":\"50.00\",\"currency\":\"AED\"}");
        String okSig = crypto.signDetachedPayload(icpTokenJwe + "." + okReqJwe);

        roleError = assertThrows(BioPayException.class, () -> service.queryInstrument(
                "idem-norole-01", "bpip-no-role", Set.of("payments"), "m-02", icpTokenJwe, okReqJwe, okSig));

        String rawBioReqJwe = crypto.encryptPayload("{\"merchantId\":\"m-02\",\"biometricTemplate\":\"BASE64_RAW_FACE\"}");
        String rawBioSig = crypto.signDetachedPayload(icpTokenJwe + "." + rawBioReqJwe);
        biometricDataError = assertThrows(BioPayException.class, () -> service.queryInstrument(
                "idem-rawbio-01", "bpip-01", Set.of("biometric-payments"), "m-02", icpTokenJwe, rawBioReqJwe, rawBioSig));
    }

    @Then("both requests fail closed with explicit error codes {string} and {string} and zero partial state is written")
    public void thenBothFailClosedWithZeroState(String expectedRoleCode, String expectedBioCode) {
        assertNotNull(roleError);
        assertEquals(expectedRoleCode, roleError.errorCode());
        assertNotNull(biometricDataError);
        assertEquals(expectedBioCode, biometricDataError.errorCode());
        assertEquals(0, repository.countQueries());
    }

    @When("the BioPay draft verification and {string} with Idempotency-Key {string} run twice")
    public void whenBioPayVerificationAndQueryRunTwice(String endpoint, String idempotencyKey) {
        assertEquals("POST /instrument-query", endpoint);
        firstArtifactReport = BioPayDraftSpecVerifier.verify(designNoteMarkdown, draftOpenApiYaml);
        secondArtifactReport = BioPayDraftSpecVerifier.verify(designNoteMarkdown, draftOpenApiYaml);

        String icpTokenJwe = crypto.encryptPayload("{\"iss\":\"icp.gov.ae\",\"subHash\":\"sha256:cust-token-03\"}");
        String reqJwe = crypto.encryptPayload("{\"merchantId\":\"m-03\",\"amount\":\"100.00\",\"currency\":\"AED\"}");
        String sig = crypto.signDetachedPayload(icpTokenJwe + "." + reqJwe);

        firstQueryResult = service.queryInstrument(
                idempotencyKey, "bpip-client-03", bpipRoles, "m-03", icpTokenJwe, reqJwe, sig);
        secondQueryResult = service.queryInstrument(
                idempotencyKey, "bpip-client-03", bpipRoles, "m-03", icpTokenJwe, reqJwe, sig);

        String otherReqJwe = crypto.encryptPayload("{\"merchantId\":\"m-03\",\"amount\":\"999.00\",\"currency\":\"AED\"}");
        String otherSig = crypto.signDetachedPayload(icpTokenJwe + "." + otherReqJwe);
        conflictError = assertThrows(BioPayException.class, () -> service.queryInstrument(
                idempotencyKey, "bpip-client-03", bpipRoles, "m-03", icpTokenJwe, otherReqJwe, otherSig));
    }

    @Then("both artifact digests and query responses are identical with zero duplicate records and a conflicting replay fails with {string}")
    public void thenIdempotentAndConflictRejected(String expectedConflictCode) {
        assertEquals(firstArtifactReport, secondArtifactReport);
        assertEquals(firstQueryResult, secondQueryResult);
        assertEquals(1, repository.countQueries());
        assertNotNull(conflictError);
        assertEquals(expectedConflictCode, conflictError.errorCode());
    }

    private static Path resolveRepoFile(String relative) {
        Path p1 = Path.of("../../" + relative);
        if (Files.exists(p1)) {
            return p1;
        }
        return Path.of(relative);
    }
}
