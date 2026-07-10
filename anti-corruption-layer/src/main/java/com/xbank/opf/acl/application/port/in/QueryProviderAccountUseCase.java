package com.xbank.opf.acl.application.port.in;

public interface QueryProviderAccountUseCase {
    ProviderAccountQueryResult queryAccount(ProviderAccountQueryCommand command);
}
