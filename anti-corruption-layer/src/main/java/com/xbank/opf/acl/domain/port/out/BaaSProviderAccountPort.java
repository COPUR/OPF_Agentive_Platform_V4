package com.xbank.opf.acl.domain.port.out;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.domain.model.ProviderAccount;

public interface BaaSProviderAccountPort {
    ProviderAccount fetchAccount(ProviderAccountQueryCommand command);
}
