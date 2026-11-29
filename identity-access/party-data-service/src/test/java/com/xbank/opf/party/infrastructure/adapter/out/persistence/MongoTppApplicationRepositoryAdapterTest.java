package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.TppAdmissionStatus;
import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.model.TppEvidence;
import com.xbank.opf.party.domain.model.TppReviewerDecision;
import com.xbank.opf.party.domain.port.out.IdpClient;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

class MongoTppApplicationRepositoryAdapterTest {

    @Test
    void savesAndLoadsProvisionedTppApplicationWithEvidenceAndAuditTrail() {
        TppApplicationMongoRepository mongoRepository = mock(TppApplicationMongoRepository.class);
        MongoTppApplicationRepositoryAdapter adapter = new MongoTppApplicationRepositoryAdapter(mongoRepository);

        Instant submittedAt = Instant.parse("2026-11-29T09:00:00Z");
        TppApplication submitted = TppApplication.submit(
                "tpp-mongo-1",
                "Nebras FinTech",
                ConsentScope.parseRequired("accounts payments"),
                35.0d,
                TppReviewerDecision.APPROVED,
                "compliance-lead",
                List.of(new TppEvidence("TRADE_LICENSE", "doc://license-99", submittedAt)),
                submittedAt
        );
        IdpClient client = new IdpClient("keycloak", "tpp-nebras-fintech", "secret-val", submittedAt.plusSeconds(10));
        TppApplication provisioned = submitted.provision(client, submittedAt.plusSeconds(10));

        when(mongoRepository.save(any(TppApplicationDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mongoRepository.findById("tpp-mongo-1")).thenAnswer(inv -> Optional.of(TppApplicationDocument.fromDomain(provisioned)));
        when(mongoRepository.findById("tpp-missing")).thenReturn(Optional.empty());

        TppApplication saved = adapter.save(provisioned);
        Optional<TppApplication> loaded = adapter.findById("tpp-mongo-1");

        ArgumentCaptor<TppApplicationDocument> captor = ArgumentCaptor.forClass(TppApplicationDocument.class);
        verify(mongoRepository).save(captor.capture());
        assertThat(captor.getValue().getApplicationId()).isEqualTo("tpp-mongo-1");
        assertThat(captor.getValue().getStatus()).isEqualTo(TppAdmissionStatus.PROVISIONED.name());
        assertThat(captor.getValue().getClientId()).isEqualTo("tpp-nebras-fintech");
        assertThat(captor.getValue().getEvidence()).hasSize(1);
        assertThat(captor.getValue().getAuditTrail()).hasSizeGreaterThanOrEqualTo(5);

        assertThat(saved).isEqualTo(provisioned);
        assertThat(loaded).contains(provisioned);
        assertThat(adapter.findById("tpp-missing")).isEmpty();
    }

    @Test
    void tppApplicationDocumentDeclaresMongoCollectionAndIndexMetadata() throws NoSuchFieldException {
        Document doc = TppApplicationDocument.class.getAnnotation(Document.class);
        assertThat(doc).isNotNull();
        assertThat(doc.collection()).isEqualTo("tppApplications");
        assertThat(TppApplicationDocument.class.getDeclaredField("tppName").getAnnotation(Indexed.class)).isNotNull();
        assertThat(TppApplicationDocument.class.getDeclaredField("status").getAnnotation(Indexed.class)).isNotNull();
        Indexed clientIdIndex = TppApplicationDocument.class.getDeclaredField("clientId").getAnnotation(Indexed.class);
        assertThat(clientIdIndex).isNotNull();
        assertThat(clientIdIndex.sparse()).isTrue();
    }
}
