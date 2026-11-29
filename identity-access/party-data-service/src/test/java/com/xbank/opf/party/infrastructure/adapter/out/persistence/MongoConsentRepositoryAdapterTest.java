package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

class MongoConsentRepositoryAdapterTest {

    @Test
    void savesAndLoadsAuthorisedConsentThroughTypedMongoDocument() {
        ConsentMongoRepository mongoRepository = mock(ConsentMongoRepository.class);
        MongoConsentRepositoryAdapter adapter = new MongoConsentRepositoryAdapter(mongoRepository);

        Instant createdAt = Instant.parse("2026-11-29T10:00:00Z");
        Consent authorised = Consent.create("c-mongo-1", ConsentScope.parseRequired("accounts balances"), createdAt, Duration.ofMinutes(30))
                .authorize(createdAt.plusSeconds(30));

        when(mongoRepository.save(any(ConsentDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mongoRepository.findById("c-mongo-1")).thenAnswer(inv -> Optional.of(ConsentDocument.fromDomain(authorised)));
        when(mongoRepository.findById("c-missing")).thenReturn(Optional.empty());

        Consent saved = adapter.save(authorised);
        Optional<Consent> loaded = adapter.findById("c-mongo-1");

        ArgumentCaptor<ConsentDocument> captor = ArgumentCaptor.forClass(ConsentDocument.class);
        verify(mongoRepository).save(captor.capture());
        assertThat(captor.getValue().getConsentId()).isEqualTo("c-mongo-1");
        assertThat(captor.getValue().getStatus()).isEqualTo(ConsentStatus.AUTHORISED.name());
        assertThat(captor.getValue().getScopes()).containsExactlyInAnyOrder("accounts", "balances");

        assertThat(saved).isEqualTo(authorised);
        assertThat(loaded).contains(authorised);
        assertThat(adapter.findById("c-missing")).isEmpty();
    }

    @Test
    void consentAndPartyDocumentsDeclareMongoCollectionAndIndexMetadata() throws NoSuchFieldException {
        Document consentDoc = ConsentDocument.class.getAnnotation(Document.class);
        assertThat(consentDoc).isNotNull();
        assertThat(consentDoc.collection()).isEqualTo("consents");
        assertThat(ConsentDocument.class.getDeclaredField("status").getAnnotation(Indexed.class)).isNotNull();
        assertThat(ConsentDocument.class.getDeclaredField("expiresAt").getAnnotation(Indexed.class)).isNotNull();

        Document partyDoc = PartyProfileDocument.class.getAnnotation(Document.class);
        assertThat(partyDoc).isNotNull();
        assertThat(partyDoc.collection()).isEqualTo("partyProfiles");
        Indexed nationalIdIndex = PartyProfileDocument.class.getDeclaredField("nationalId").getAnnotation(Indexed.class);
        assertThat(nationalIdIndex).isNotNull();
        assertThat(nationalIdIndex.unique()).isTrue();
    }
}
