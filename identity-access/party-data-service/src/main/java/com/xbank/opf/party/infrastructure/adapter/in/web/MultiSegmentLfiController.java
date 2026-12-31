package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageMultiSegmentLfiUseCase;
import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.MultiSegmentLfiException;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentedAccountsQueryResult;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import com.xbank.opf.party.domain.model.TenantDiscoveryResult;
import com.xbank.opf.party.domain.model.TenantRegistrationReceipt;
import java.time.Instant;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-76: UAE Open Finance v2.1 multi-segment LFI API Hub tenant registration,
 * multi-tenant Confirmation of Payee / AISP endpoint discovery, and segment-isolated account access.
 */
@RestController
public class MultiSegmentLfiController {

    private static final String HOT_PATH_QUERIES_HEADER = "X-Hot-Path-Queries";

    private final ManageMultiSegmentLfiUseCase useCase;

    public MultiSegmentLfiController(ManageMultiSegmentLfiUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/internal/sca/multi-segment/tenants")
    public ResponseEntity<TenantRegistrationReceipt> registerTenant(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) RegisterSegmentTenantRequest request
    ) {
        if (request == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "Request body is required");
        }
        String baseUri = request.apiHubBaseUri() == null ? "" : request.apiHubBaseUri().trim();
        String copUri = (request.copEndpointUri() == null || request.copEndpointUri().isBlank())
                ? baseUri + "/cop/verify"
                : request.copEndpointUri().trim();
        String accUri = (request.accountsEndpointUri() == null || request.accountsEndpointUri().isBlank())
                ? baseUri + "/aisp/accounts"
                : request.accountsEndpointUri().trim();
        boolean active = request.active() == null || request.active();

        LfiSegmentTenant tenant = new LfiSegmentTenant(
                request.tenantId(),
                request.lfiCode(),
                LfiCustomerSegment.parse(request.segment()),
                baseUri,
                copUri,
                accUri,
                active,
                Instant.now()
        );
        TenantRegistrationReceipt receipt = useCase.registerSegmentTenant(idempotencyKey, tenant);
        HttpStatus status = receipt.duplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(HOT_PATH_QUERIES_HEADER, String.valueOf(receipt.hotPathQueryCount()))
                .body(receipt);
    }

    @PostMapping("/internal/sca/multi-segment/accounts")
    public ResponseEntity<SegmentedBankAccount> registerAccount(
            @RequestBody(required = false) RegisterSegmentedAccountRequest request
    ) {
        if (request == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "Request body is required");
        }
        SegmentedBankAccount saved = useCase.registerSegmentedAccount(new SegmentedBankAccount(
                request.accountId(),
                request.iban(),
                request.lfiCode(),
                request.tenantId(),
                LfiCustomerSegment.parse(request.segment()),
                request.psuId(),
                request.accountHolderName(),
                request.currency()
        ));
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PostMapping("/internal/sca/multi-segment/consents")
    public ResponseEntity<SegmentBoundConsent> createSegmentConsent(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) CreateSegmentConsentRequest request
    ) {
        if (request == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "Request body is required");
        }
        SegmentBoundConsent consent = useCase.createSegmentConsent(
                idempotencyKey,
                request.lfiCode(),
                LfiCustomerSegment.parse(request.segment()),
                request.psuId(),
                request.tppId()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(consent);
    }

    @GetMapping("/open-banking/v3.1/discovery/tenants")
    public ResponseEntity<TenantDiscoveryResult> discoverTenant(
            @RequestParam(required = false) String lfiCode,
            @RequestParam(required = false) String iban,
            @RequestParam(required = false) String segmentHint
    ) {
        Optional<LfiCustomerSegment> hint = (segmentHint == null || segmentHint.isBlank())
                ? Optional.empty()
                : Optional.of(LfiCustomerSegment.parse(segmentHint));
        TenantDiscoveryResult result = useCase.discoverAccountTenant(lfiCode, iban, hint);
        return ResponseEntity.ok()
                .header(HOT_PATH_QUERIES_HEADER, String.valueOf(result.hotPathQueryCount()))
                .body(result);
    }

    @GetMapping("/open-banking/v3.1/multi-segment/consents/{consentId}/accounts")
    public ResponseEntity<SegmentedAccountsQueryResult> getSegmentAccounts(
            @PathVariable String consentId,
            @RequestParam(required = false) String segment,
            Authentication authentication
    ) {
        Optional<LfiCustomerSegment> override = (segment == null || segment.isBlank())
                ? Optional.empty()
                : Optional.of(LfiCustomerSegment.parse(segment));
        String tppId = extractTppClientId(authentication);
        SegmentedAccountsQueryResult result = useCase.queryAuthorisedSegmentAccounts(consentId, tppId, override);
        return ResponseEntity.ok()
                .header(HOT_PATH_QUERIES_HEADER, String.valueOf(result.hotPathQueryCount()))
                .body(result);
    }

    @ExceptionHandler(MultiSegmentLfiException.class)
    public ResponseEntity<ErrorResponse> handleException(MultiSegmentLfiException ex) {
        return ResponseEntity.status(ex.httpStatus())
                .body(new ErrorResponse(ex.errorCode(), ex.getMessage()));
    }

    private static String extractTppClientId(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth && authentication.isAuthenticated()) {
            Jwt jwt = jwtAuth.getToken();
            String clientId = jwt.getClaimAsString("client_id");
            if (clientId != null && !clientId.isBlank()) {
                return clientId.trim();
            }
            String azp = jwt.getClaimAsString("azp");
            if (azp != null && !azp.isBlank()) {
                return azp.trim();
            }
            if (jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
                return jwt.getSubject().trim();
            }
        }
        return "tpp-unknown";
    }

    public record RegisterSegmentTenantRequest(
            String tenantId,
            String lfiCode,
            String segment,
            String apiHubBaseUri,
            String copEndpointUri,
            String accountsEndpointUri,
            Boolean active
    ) {
    }

    public record RegisterSegmentedAccountRequest(
            String accountId,
            String iban,
            String lfiCode,
            String tenantId,
            String segment,
            String psuId,
            String accountHolderName,
            String currency
    ) {
    }

    public record CreateSegmentConsentRequest(
            String lfiCode,
            String segment,
            String psuId,
            String tppId
    ) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
