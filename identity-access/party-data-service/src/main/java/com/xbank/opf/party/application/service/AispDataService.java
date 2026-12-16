package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.QueryAispDataUseCase;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.port.out.AispDataPort;

import java.util.List;
import java.util.Objects;

/**
 * Orchestrates consent-enforced AISP reads for OF-J1 with bounded page sizes.
 */
public class AispDataService implements QueryAispDataUseCase {
    private static final int DEFAULT_MAX_PAGE_SIZE = 50;

    private final ManageConsentUseCase manageConsentUseCase;
    private final AispDataPort aispDataPort;
    private final int maxPageSize;

    public AispDataService(ManageConsentUseCase manageConsentUseCase, AispDataPort aispDataPort) {
        this(manageConsentUseCase, aispDataPort, DEFAULT_MAX_PAGE_SIZE);
    }

    public AispDataService(
            ManageConsentUseCase manageConsentUseCase,
            AispDataPort aispDataPort,
            int maxPageSize
    ) {
        this.manageConsentUseCase = Objects.requireNonNull(manageConsentUseCase, "manageConsentUseCase is required");
        this.aispDataPort = Objects.requireNonNull(aispDataPort, "aispDataPort is required");
        if (maxPageSize < 1) {
            throw new IllegalArgumentException("maxPageSize must be >= 1");
        }
        this.maxPageSize = maxPageSize;
    }

    @Override
    public List<AispAccount> getAccounts(String consentId) {
        requireConsentId(consentId);
        manageConsentUseCase.validateAuthorizedConsent(consentId, "accounts");
        return aispDataPort.findAccounts(maxPageSize);
    }

    @Override
    public List<AispBalance> getBalances(String consentId, String accountId) {
        requireConsentId(consentId);
        requireAccountId(accountId);
        manageConsentUseCase.validateAuthorizedConsent(consentId, "balances");
        ensureAccountExists(accountId);
        return aispDataPort.findBalances(accountId, maxPageSize);
    }

    @Override
    public List<AispTransaction> getTransactions(String consentId, String accountId) {
        requireConsentId(consentId);
        requireAccountId(accountId);
        manageConsentUseCase.validateAuthorizedConsent(consentId, "transactions");
        ensureAccountExists(accountId);
        return aispDataPort.findTransactions(accountId, maxPageSize);
    }

    private void ensureAccountExists(String accountId) {
        if (aispDataPort.findAccountById(accountId).isEmpty()) {
            throw new AispAccountNotFoundException(accountId);
        }
    }

    private static void requireConsentId(String consentId) {
        if (consentId == null || consentId.isBlank()) {
            throw new IllegalArgumentException("X-Consent-ID header is required");
        }
    }

    private static void requireAccountId(String accountId) {
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("accountId is required");
        }
    }
}
