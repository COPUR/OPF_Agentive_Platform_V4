package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.CheckOzoneConnectConnectivityUseCase;
import com.xbank.opf.party.domain.model.OzoneConnectConnectivityException;
import com.xbank.opf.party.domain.model.OzoneConnectConnectivityException.ErrorCategory;
import com.xbank.opf.party.domain.model.OzoneConnectEchoCertResponse;
import com.xbank.opf.party.domain.model.OzoneConnectHelloResponse;
import com.xbank.opf.party.domain.model.PresentedCertificateMetadata;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator.MtlsValidationException;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator.MtlsValidationResult;
import jakarta.servlet.http.HttpServletRequest;
import java.security.cert.X509Certificate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-72: Ozone Connect v2.1 health check and connectivity endpoints (GET /hello, GET /hello-mtls, GET /echo-cert).
 */
@RestController
public class OzoneConnectConnectivityController {

    private final CheckOzoneConnectConnectivityUseCase useCase;
    private final MtlsCertificateBindingValidator mtlsValidator;

    public OzoneConnectConnectivityController(
            CheckOzoneConnectConnectivityUseCase useCase,
            MtlsCertificateBindingValidator mtlsValidator
    ) {
        this.useCase = useCase;
        this.mtlsValidator = mtlsValidator;
    }

    @GetMapping("/hello")
    public ResponseEntity<OzoneConnectHelloResponse> hello() {
        return ResponseEntity.ok(useCase.hello());
    }

    @GetMapping("/hello-mtls")
    public ResponseEntity<OzoneConnectHelloResponse> helloMtls(
            HttpServletRequest request,
            Authentication authentication
    ) {
        PresentedCertificateMetadata cert = validateMandatoryMtls(request, authentication);
        return ResponseEntity.ok(useCase.helloMtls(cert));
    }

    @GetMapping("/echo-cert")
    public ResponseEntity<OzoneConnectEchoCertResponse> echoCert(
            HttpServletRequest request,
            Authentication authentication
    ) {
        PresentedCertificateMetadata cert = validateMandatoryMtls(request, authentication);
        return ResponseEntity.ok(useCase.echoCertificate(cert));
    }

    @ExceptionHandler(OzoneConnectConnectivityException.class)
    public ResponseEntity<ErrorResponse> handleConnectivityException(OzoneConnectConnectivityException ex) {
        HttpStatus status = switch (ex.category()) {
            case MTLS_REFUSED -> HttpStatus.FORBIDDEN;
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case FEATURE_DISABLED -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ErrorResponse(ex.errorCode(), ex.getMessage()));
    }

    private PresentedCertificateMetadata validateMandatoryMtls(HttpServletRequest request, Authentication authentication) {
        Jwt jwt = (authentication instanceof JwtAuthenticationToken jwtAuth) ? jwtAuth.getToken() : null;
        try {
            MtlsValidationResult validated = mtlsValidator.validateRequest(request, jwt);
            return buildMetadata(request, validated);
        } catch (MtlsValidationException ex) {
            throw new OzoneConnectConnectivityException(ex.getErrorCode(), ErrorCategory.MTLS_REFUSED, ex.getMessage());
        }
    }

    private static PresentedCertificateMetadata buildMetadata(HttpServletRequest request, MtlsValidationResult validated) {
        Object attr = request.getAttribute(MtlsCertificateBindingValidator.X509_REQUEST_ATTRIBUTE);
        if (attr instanceof X509Certificate[] certs && certs.length > 0 && certs[0] != null) {
            X509Certificate leaf = certs[0];
            return new PresentedCertificateMetadata(
                    validated.thumbprint(),
                    validated.source(),
                    validated.peerPrincipal(),
                    leaf.getSubjectX500Principal() != null ? leaf.getSubjectX500Principal().getName() : "",
                    leaf.getIssuerX500Principal() != null ? leaf.getIssuerX500Principal().getName() : "",
                    leaf.getSerialNumber() != null ? leaf.getSerialNumber().toString(16) : "",
                    leaf.getNotBefore() != null ? leaf.getNotBefore().toInstant() : null,
                    leaf.getNotAfter() != null ? leaf.getNotAfter().toInstant() : null
            );
        }
        String xfccSubject = extractXfccSubject(request.getHeader(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER));
        return new PresentedCertificateMetadata(
                validated.thumbprint(),
                validated.source(),
                validated.peerPrincipal(),
                xfccSubject,
                "",
                "",
                null,
                null
        );
    }

    private static String extractXfccSubject(String xfccHeader) {
        if (xfccHeader == null || xfccHeader.isBlank()) {
            return "";
        }
        for (String part : xfccHeader.split(",", 2)[0].split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0 && "Subject".equals(part.substring(0, eq).trim())) {
                String val = part.substring(eq + 1).trim();
                return val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")
                        ? val.substring(1, val.length() - 1) : val;
            }
        }
        return "";
    }

    public record ErrorResponse(String code, String message) {}
}
