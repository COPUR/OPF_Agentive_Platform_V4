package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.QueryAispDataUseCase;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Consent-guarded Open Finance AISP data sharing endpoints for OF-J1.
 */
@RestController
@RequestMapping("/open-banking/v3.1/aisp")
public class AispDataSharingController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final QueryAispDataUseCase queryAispDataUseCase;

    public AispDataSharingController(QueryAispDataUseCase queryAispDataUseCase) {
        this.queryAispDataUseCase = queryAispDataUseCase;
    }

    @GetMapping("/accounts")
    public ResponseEntity<Map<String, Object>> getAccounts(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<Map<String, Object>> accounts = queryAispDataUseCase.getAccounts(consentId).stream()
                .map(AispDataSharingController::toAccountDto)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(envelope(Map.of("Account", accounts), "/open-banking/v3.1/aisp/accounts"));
    }

    @GetMapping("/accounts/{accountId}/balances")
    public ResponseEntity<Map<String, Object>> getBalances(
            @PathVariable String accountId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<Map<String, Object>> balances = queryAispDataUseCase.getBalances(consentId, accountId).stream()
                .map(AispDataSharingController::toBalanceDto)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(envelope(
                        Map.of("Balance", balances),
                        "/open-banking/v3.1/aisp/accounts/" + accountId + "/balances"));
    }

    @GetMapping("/accounts/{accountId}/transactions")
    public ResponseEntity<Map<String, Object>> getTransactions(
            @PathVariable String accountId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<Map<String, Object>> transactions = queryAispDataUseCase.getTransactions(consentId, accountId).stream()
                .map(AispDataSharingController::toTransactionDto)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(envelope(
                        Map.of("Transaction", transactions),
                        "/open-banking/v3.1/aisp/accounts/" + accountId + "/transactions"));
    }

    @ExceptionHandler(ConsentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleConsentNotFound(ConsentNotFoundException ex) {
        return new ErrorResponse("CONSENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(AispAccountNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleAccountNotFound(AispAccountNotFoundException ex) {
        return new ErrorResponse("ACCOUNT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(ConsentStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConsentState(ConsentStateException ex) {
        return new ErrorResponse("CONSENT_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InvalidConsentScopeException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleInsufficientScope(InvalidConsentScopeException ex) {
        return new ErrorResponse("CONSENT_SCOPE_INSUFFICIENT", ex.getMessage());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(Exception ex) {
        return new ErrorResponse("INVALID_AISP_REQUEST", ex.getMessage());
    }

    private static Map<String, Object> envelope(Map<String, Object> data, String selfLink) {
        return Map.of(
                "Data", data,
                "Links", Map.of("Self", selfLink),
                "Meta", Map.of("TotalPages", 1)
        );
    }

    private static Map<String, Object> toAccountDto(AispAccount account) {
        return Map.of(
                "AccountId", account.accountId(),
                "Currency", account.currency(),
                "AccountType", account.accountType(),
                "AccountSubType", account.accountSubType(),
                "Nickname", account.nickname(),
                "Account", List.of(Map.of(
                        "SchemeName", "IBAN",
                        "Identification", account.iban()
                ))
        );
    }

    private static Map<String, Object> toBalanceDto(AispBalance balance) {
        return Map.of(
                "AccountId", balance.accountId(),
                "Type", balance.balanceType(),
                "CreditDebitIndicator", balance.creditDebitIndicator(),
                "DateTime", balance.dateTime().toString(),
                "Amount", Map.of(
                        "Amount", balance.amount(),
                        "Currency", balance.currency()
                )
        );
    }

    private static Map<String, Object> toTransactionDto(AispTransaction tx) {
        return Map.of(
                "TransactionId", tx.transactionId(),
                "AccountId", tx.accountId(),
                "CreditDebitIndicator", tx.creditDebitIndicator(),
                "Status", tx.status(),
                "BookingDateTime", tx.bookingDateTime().toString(),
                "TransactionInformation", tx.reference(),
                "Amount", Map.of(
                        "Amount", tx.amount(),
                        "Currency", tx.currency()
                )
        );
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record ErrorResponse(String code, String message) {
    }
}
