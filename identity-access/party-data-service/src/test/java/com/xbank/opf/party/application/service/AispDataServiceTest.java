package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AispDataServiceTest {

    @Test
    void enforcesPageSizeLimitAndRejectsBlankHeadersOrUnknownAccount() {
        ConsentManagementService consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        InMemoryAispDataAdapter adapter = new InMemoryAispDataAdapter();
        AispDataService service = new AispDataService(consentService, adapter, 1);

        assertThatThrownBy(() -> new AispDataService(consentService, adapter, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.getAccounts(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("X-Consent-ID");
        assertThatThrownBy(() -> service.getBalances("c-1", " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("accountId");

        var consent = consentService.createConsent("accounts balances transactions", Duration.ofMinutes(10));
        consentService.authorizeConsent(consent.consentId());

        assertThat(service.getAccounts(consent.consentId())).hasSize(1);
        assertThat(service.getBalances(consent.consentId(), "OPF-ACC-001")).hasSize(1);
        assertThat(service.getTransactions(consent.consentId(), "OPF-ACC-001")).hasSize(1);
        assertThatThrownBy(() -> service.getBalances(consent.consentId(), "UNKNOWN-ACC"))
                .isInstanceOf(AispAccountNotFoundException.class);
        assertThatThrownBy(() -> service.getTransactions(consent.consentId(), "UNKNOWN-ACC"))
                .isInstanceOf(AispAccountNotFoundException.class);
    }
}
