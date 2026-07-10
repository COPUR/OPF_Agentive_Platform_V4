package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.domain.model.ProviderAccount;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemorySilverCopyAccountAdapterTest {

    @Test
    void returnsOnlyFreshSilverCopyAccounts() {
        InMemorySilverCopyAccountAdapter adapter = new InMemorySilverCopyAccountAdapter();
        Instant now = Instant.parse("2026-07-10T05:00:00Z");
        adapter.upsert(ProviderAccount.currentAccount("ACC-1", "baas-ACC-1", "AED", now));

        var fresh = adapter.findFreshAccount("ACC-1", now.minusSeconds(30));
        var stale = adapter.findFreshAccount("ACC-1", now.plusSeconds(1));

        assertTrue(fresh.isPresent());
        assertTrue(fresh.get().silverCopy());
        assertTrue(stale.isEmpty());
    }
}
