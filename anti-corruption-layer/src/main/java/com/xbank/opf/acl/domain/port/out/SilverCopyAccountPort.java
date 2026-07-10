package com.xbank.opf.acl.domain.port.out;

import com.xbank.opf.acl.domain.model.ProviderAccount;

import java.time.Instant;
import java.util.Optional;

public interface SilverCopyAccountPort {
    Optional<ProviderAccount> findFreshAccount(String accountId, Instant notOlderThan);
}
