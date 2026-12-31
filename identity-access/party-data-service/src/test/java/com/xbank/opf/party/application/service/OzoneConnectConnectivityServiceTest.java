package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.OzoneConnectConnectivityException;
import com.xbank.opf.party.domain.model.OzoneConnectEchoCertResponse;
import com.xbank.opf.party.domain.model.OzoneConnectHelloResponse;
import com.xbank.opf.party.domain.model.PresentedCertificateMetadata;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OzoneConnectConnectivityServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-31T09:30:00Z");

    private OzoneConnectConnectivityService service;
    private PresentedCertificateMetadata validCert;

    @BeforeEach
    void setUp() {
        service = new OzoneConnectConnectivityService("party-data-service", 250L, true, Clock.fixed(NOW, ZoneOffset.UTC));
        validCert = new PresentedCertificateMetadata(
                "valid-x5t-s256-thumbprint-0000000000000000000000",
                "X-Client-Cert-Thumbprint",
                "kong-mtls-gateway",
                "CN=api-hub.nebras.ae",
                "CN=Nebras CA",
                "9901",
                NOW.minusSeconds(3600),
                NOW.plusSeconds(3600)
        );
    }

    @Test
    void respondsToHelloHelloMtlsAndEchoCertWithoutExposingSecrets() {
        OzoneConnectHelloResponse h = service.hello();
        assertEquals("UP", h.status());
        assertEquals("v2.1", h.ozoneConnectVersion());
        assertFalse(h.mtlsVerified());
        assertEquals(250L, h.responseTimePolicyMs());

        OzoneConnectHelloResponse hm = service.helloMtls(validCert);
        assertEquals("UP", hm.status());
        assertTrue(hm.mtlsVerified());

        OzoneConnectEchoCertResponse ec = service.echoCertificate(validCert);
        assertTrue(ec.verified());
        assertEquals(validCert.thumbprintX5tS256(), ec.thumbprintX5tS256());
        assertEquals(validCert.subjectDn(), ec.subjectDn());
        assertEquals(validCert.issuerDn(), ec.issuerDn());
        assertEquals("9901", ec.serialNumber());
    }

    @Test
    void refusesMissingInvalidOrSecretBearingCertificateAndRespectsKillSwitch() {
        OzoneConnectConnectivityService disabled = new OzoneConnectConnectivityService("party-data-service", 250L, false);
        OzoneConnectConnectivityException offEx = assertThrows(OzoneConnectConnectivityException.class, disabled::hello);
        assertEquals("CONNECTIVITY_FEATURE_DISABLED", offEx.errorCode());
        assertEquals(OzoneConnectConnectivityException.ErrorCategory.FEATURE_DISABLED, offEx.category());

        OzoneConnectConnectivityException missing = assertThrows(OzoneConnectConnectivityException.class, () -> service.helloMtls(null));
        assertEquals("MTLS_CERT_MISSING", missing.errorCode());
        assertEquals(OzoneConnectConnectivityException.ErrorCategory.MTLS_REFUSED, missing.category());

        PresentedCertificateMetadata blankThumb = new PresentedCertificateMetadata(
                "  ", "X-Client-Cert-Thumbprint", "kong", "", "", "", null, null);
        assertEquals("MTLS_CERT_MISSING",
                assertThrows(OzoneConnectConnectivityException.class, () -> service.echoCertificate(blankThumb)).errorCode());

        PresentedCertificateMetadata secretLeak = new PresentedCertificateMetadata(
                validCert.thumbprintX5tS256(), "X-SSL-Client-Cert", "peer",
                "-----BEGIN PRIVATE KEY-----MIIE", "CN=CA", "1", null, null);
        OzoneConnectConnectivityException leakEx = assertThrows(
                OzoneConnectConnectivityException.class, () -> service.echoCertificate(secretLeak));
        assertEquals("CERT_SECRET_EXPOSURE_BLOCKED", leakEx.errorCode());
        assertEquals(OzoneConnectConnectivityException.ErrorCategory.VALIDATION, leakEx.category());
    }
}
