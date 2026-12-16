package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class InMemoryAispDataAdapter implements AispDataPort {

    private static final Instant SNAPSHOT_TIME = Instant.parse("2026-12-16T00:00:00Z");

    private static final List<AispAccount> ACCOUNTS = List.of(
            new AispAccount(
                    "OPF-ACC-001",
                    "AED",
                    "Personal",
                    "CurrentAccount",
                    "Al Tareq Operating Account",
                    "AE070331234567890123456"
            ),
            new AispAccount(
                    "OPF-ACC-002",
                    "AED",
                    "Business",
                    "Savings",
                    "UAE Treasury Reserve",
                    "AE490339876543210987654"
            )
    );

    private static final Map<String, List<AispBalance>> BALANCES = Map.of(
            "OPF-ACC-001", List.of(
                    new AispBalance("OPF-ACC-001", "InterimAvailable", "18450.00", "AED", "Credit", SNAPSHOT_TIME),
                    new AispBalance("OPF-ACC-001", "InterimBooked", "19200.00", "AED", "Credit", SNAPSHOT_TIME)
            ),
            "OPF-ACC-002", List.of(
                    new AispBalance("OPF-ACC-002", "InterimAvailable", "125000.00", "AED", "Credit", SNAPSHOT_TIME)
            )
    );

    private static final Map<String, List<AispTransaction>> TRANSACTIONS = Map.of(
            "OPF-ACC-001", List.of(
                    new AispTransaction(
                            "TX-OPF-001",
                            "OPF-ACC-001",
                            "420.50",
                            "AED",
                            "Debit",
                            "Booked",
                            SNAPSHOT_TIME.minusSeconds(7200),
                            "DEWA Utility AutoPay"
                    ),
                    new AispTransaction(
                            "TX-OPF-002",
                            "OPF-ACC-001",
                            "25000.00",
                            "AED",
                            "Credit",
                            "Booked",
                            SNAPSHOT_TIME.minusSeconds(86400),
                            "Payroll Settlement"
                    )
            ),
            "OPF-ACC-002", List.of(
                    new AispTransaction(
                            "TX-OPF-003",
                            "OPF-ACC-002",
                            "12500.00",
                            "AED",
                            "Credit",
                            "Booked",
                            SNAPSHOT_TIME.minusSeconds(172800),
                            "Treasury Sweep"
                    )
            )
    );

    @Override
    public List<AispAccount> findAccounts(int limit) {
        return ACCOUNTS.stream().limit(Math.max(1, limit)).toList();
    }

    @Override
    public Optional<AispAccount> findAccountById(String accountId) {
        return ACCOUNTS.stream()
                .filter(account -> account.accountId().equals(accountId))
                .findFirst();
    }

    @Override
    public List<AispBalance> findBalances(String accountId, int limit) {
        return BALANCES.getOrDefault(accountId, List.of()).stream()
                .limit(Math.max(1, limit))
                .toList();
    }

    @Override
    public List<AispTransaction> findTransactions(String accountId, int limit) {
        return TRANSACTIONS.getOrDefault(accountId, List.of()).stream()
                .limit(Math.max(1, limit))
                .toList();
    }
}
