package com.xbank.opf.party.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class BioPayDraftSpecVerifierTest {

    @Test
    void verifiesCommittedBioPayDesignNoteAndOpenApiStub() throws IOException {
        String designNote = Files.readString(resolveRepoFile("docs/architecture/opf-69-biopay-biometric-payments-draft-v4.md"));
        String stubSpec = Files.readString(resolveRepoFile("docs/api/biopay-v2.2-alpha1-instrument-query-stub-openapi-3.1.yaml"));

        BioPayDraftArtifactReport report = BioPayDraftSpecVerifier.verify(designNote, stubSpec);
        assertTrue(report.draftMarked());
        assertTrue(report.signedAndEncryptedModelled());
        assertTrue(report.zeroBiometricPolicyVerified());
        assertTrue(report.allPaymentRailsCovered());
        assertTrue(report.roleGuardDocumented());
        assertEquals(64, report.sha256().length());
    }

    @Test
    void rejectsIncompleteOrPolicyViolatingDraftArtifactsFailClosed() {
        String validNote = """
                # OPF-69 BioPay v2.2-alpha1 Draft Design Note
                Status: upcoming draft (v2.2-alpha1) — Draft only.
                POST /instrument-query uses client credentials, ICP identity token, JWS signature, and AES-256-GCM JWE encryption.
                Rails: INSTANT_PAYMENTS, CBDC, NATIONAL_CARD_SCHEME.
                Required BPIP role: biometric-payments.
                Zero biometric data is stored or logged.
                """;
        String validStub = """
                openapi: 3.1.0
                info:
                  title: UAE BioPay Instrument Query Draft Stub
                  version: 2.2.0-alpha.1
                  x-spec-status: upcoming-draft
                  x-biometric-data-policy: zero-storage-zero-logging
                paths:
                  /instrument-query:
                    post:
                      operationId: queryBioPayInstrument
                      x-required-role: biometric-payments
                      x-payload-protection: JWS+JWE
                components:
                  schemas:
                    BioPayRail:
                      enum: [INSTANT_PAYMENTS, CBDC, NATIONAL_CARD_SCHEME]
                """;

        assertErr("EMPTY_DESIGN_NOTE", "", validStub);
        assertErr("EMPTY_OPENAPI_STUB", validNote, " ");
        assertErr("MISSING_DRAFT_STATUS", validNote.replace("v2.2-alpha1", "final"), validStub);
        assertErr("MISSING_INSTRUMENT_QUERY_PATH", validNote, validStub.replace("/instrument-query:", "/other:"));
        assertErr("MISSING_SIGNED_ENCRYPTED_PAYLOAD_SPEC", validNote.replace("JWS", "plain"), validStub);
        assertErr("MISSING_PAYMENT_RAIL_COVERAGE", validNote.replace("CBDC", "WIRE"), validStub);
        assertErr("MISSING_BIOMETRIC_PAYMENTS_ROLE", validNote, validStub.replace("biometric-payments", "payments"));
        assertErr("MISSING_ZERO_BIOMETRIC_POLICY", validNote, validStub.replace("zero-storage-zero-logging", "store-all"));
        assertErr("FORBIDDEN_BIOMETRIC_SCHEMA_FIELD", validNote, validStub + "\n      biometricTemplate:\n        type: string\n");
        assertThrows(IllegalStateException.class, () -> BioPayDraftSpecVerifier.digestHex("probe", "NO_SUCH_ALGO"));
    }

    private static void assertErr(String code, String note, String stub) {
        BioPayException ex = assertThrows(BioPayException.class, () -> BioPayDraftSpecVerifier.verify(note, stub));
        assertEquals(code, ex.errorCode());
    }

    private static Path resolveRepoFile(String relative) {
        Path p1 = Path.of("../../" + relative);
        if (Files.exists(p1)) {
            return p1;
        }
        return Path.of(relative);
    }
}
