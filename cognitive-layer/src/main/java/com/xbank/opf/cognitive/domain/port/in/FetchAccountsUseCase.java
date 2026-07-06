package com.xbank.opf.cognitive.domain.port.in;

public interface FetchAccountsUseCase {
    String fetchAccounts(String authorizationHeader);
}
