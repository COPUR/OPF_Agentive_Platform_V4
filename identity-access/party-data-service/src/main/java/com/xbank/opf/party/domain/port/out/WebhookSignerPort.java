package com.xbank.opf.party.domain.port.out;

public interface WebhookSignerPort {

    String signPayload(String signingKeyAlias, String canonicalPayload);
}
