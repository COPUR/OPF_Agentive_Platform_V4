package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;

import java.util.List;

public interface QueryAispDataUseCase {
    List<AispAccount> getAccounts(String consentId);

    List<AispBalance> getBalances(String consentId, String accountId);

    List<AispTransaction> getTransactions(String consentId, String accountId);
}
