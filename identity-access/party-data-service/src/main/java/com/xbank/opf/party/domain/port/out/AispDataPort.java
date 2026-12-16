package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;

import java.util.List;
import java.util.Optional;

public interface AispDataPort {
    List<AispAccount> findAccounts(int limit);

    Optional<AispAccount> findAccountById(String accountId);

    List<AispBalance> findBalances(String accountId, int limit);

    List<AispTransaction> findTransactions(String accountId, int limit);
}
