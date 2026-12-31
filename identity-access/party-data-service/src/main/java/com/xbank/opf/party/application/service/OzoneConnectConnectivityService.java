package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.CheckOzoneConnectConnectivityUseCase;
import com.xbank.opf.party.domain.model.OzoneConnectConnectivityException;
import com.xbank.opf.party.domain.model.OzoneConnectConnectivityException.ErrorCategory;
import com.xbank.opf.party.domain.model.OzoneConnectEchoCertResponse;
import com.xbank.opf.party.domain.model.OzoneConnectHelloResponse;
import com.xbank.opf.party.domain.model.PresentedCertificateMetadata;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * OPF-72: Stateless, zero-external-I/O Ozone Connect v2.1 connectivity service enforcing mandatory mTLS
 * certificate presentation on /hello-mtls and /echo-cert and blocking any secret material from certificate echoes.
 */
public class OzoneConnectConnectivityService implements CheckOzoneConnectConnectivityUseCase {

    private static final String OZONE_CONNECT_VERSION = "v2.1";
    private static final List<String> FORBIDDEN_SECRET_MARKERS = List.of(
            "private key",
            "bearer ",
            "password=",
            "client_secret"
    );

    private final String serviceName;
    private final long responseTimePolicyMs;
    private final boolean enabled;
    private final Clock clock;

    public OzoneConnectConnectivityService(String serviceName, long responseTimePolicyMs, boolean enabled) {
        this(serviceName, responseTimePolicyMs, enabled, Clock.systemUTC());
    }

    public OzoneConnectConnectivityService(
            String serviceName,
            long responseTimePolicyMs,
            boolean enabled,
            Clock clock
    ) {
        this.serviceName = Objects.requireNonNull(serviceName, "serviceName is required");
        this.responseTimePolicyMs = Math.max(1L, responseTimePolicyMs);
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public OzoneConnectHelloResponse hello() {
        requireEnabled();
        return new OzoneConnectHelloResponse(
                "UP",
                serviceName,
                OZONE_CONNECT_VERSION,
                false,
                responseTimePolicyMs,
                clock.instant()
        );
    }

    @Override
    public OzoneConnectHelloResponse helloMtls(PresentedCertificateMetadata certificate) {
        requireEnabled();
        requireValidCertificate(certificate);
        return new OzoneConnectHelloResponse(
                "UP",
                serviceName,
                OZONE_CONNECT_VERSION,
                true,
                responseTimePolicyMs,
                clock.instant()
        );
    }

    @Override
    public OzoneConnectEchoCertResponse echoCertificate(PresentedCertificateMetadata certificate) {
        requireEnabled();
        requireValidCertificate(certificate);
        ensureNoSecretMaterial(certificate.thumbprintX5tS256());
        ensureNoSecretMaterial(certificate.certificateSource());
        ensureNoSecretMaterial(certificate.peerPrincipal());
        ensureNoSecretMaterial(certificate.subjectDn());
        ensureNoSecretMaterial(certificate.issuerDn());
        ensureNoSecretMaterial(certificate.serialNumber());

        return new OzoneConnectEchoCertResponse(
                true,
                certificate.thumbprintX5tS256(),
                safeText(certificate.certificateSource()),
                safeText(certificate.peerPrincipal()),
                safeText(certificate.subjectDn()),
                safeText(certificate.issuerDn()),
                safeText(certificate.serialNumber()),
                certificate.notBefore(),
                certificate.notAfter(),
                responseTimePolicyMs,
                clock.instant()
        );
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new OzoneConnectConnectivityException(
                    "CONNECTIVITY_FEATURE_DISABLED",
                    ErrorCategory.FEATURE_DISABLED,
                    "Ozone Connect connectivity endpoints are disabled via OPF_CONNECTIVITY_ENABLED kill switch"
            );
        }
    }

    private static void requireValidCertificate(PresentedCertificateMetadata certificate) {
        if (certificate == null || certificate.thumbprintX5tS256() == null || certificate.thumbprintX5tS256().isBlank()) {
            throw new OzoneConnectConnectivityException(
                    "MTLS_CERT_MISSING",
                    ErrorCategory.MTLS_REFUSED,
                    "Valid mTLS client certificate is required"
            );
        }
    }

    private static void ensureNoSecretMaterial(String field) {
        if (field == null || field.isBlank()) {
            return;
        }
        String lower = field.toLowerCase(Locale.ROOT);
        for (String marker : FORBIDDEN_SECRET_MARKERS) {
            if (lower.contains(marker)) {
                throw new OzoneConnectConnectivityException(
                        "CERT_SECRET_EXPOSURE_BLOCKED",
                        ErrorCategory.VALIDATION,
                        "Secret material detected in certificate metadata; response blocked fail-closed"
                );
            }
        }
    }

    private static String safeText(String value) {
        return value == null ? "" : value;
    }
}
