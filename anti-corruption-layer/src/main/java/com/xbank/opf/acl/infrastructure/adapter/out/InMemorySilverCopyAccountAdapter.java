package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.domain.model.ProviderAccount;
import com.xbank.opf.acl.domain.port.out.SilverCopyAccountPort;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class InMemorySilverCopyAccountAdapter implements SilverCopyAccountPort {

    private final Map<String, ProviderAccount> accounts = new ConcurrentHashMap<>();

    public void upsert(ProviderAccount account) {
        accounts.put(account.accountId(), account.asSilverCopy());
    }

    @Override
    public Optional<ProviderAccount> findFreshAccount(String accountId, Instant notOlderThan) {
        return Optional.ofNullable(accounts.get(accountId))
                .filter(account -> account.isFreshEnough(notOlderThan));
    }
}
