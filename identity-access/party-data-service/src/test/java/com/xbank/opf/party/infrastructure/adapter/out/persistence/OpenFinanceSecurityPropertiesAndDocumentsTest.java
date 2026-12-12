package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.*;
import com.xbank.opf.party.infrastructure.config.security.OpenFinanceSecurityProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenFinanceSecurityPropertiesAndDocumentsTest {

    @Test
    void exercisesSecurityPropertiesGettersAndSetters() {
        OpenFinanceSecurityProperties props = new OpenFinanceSecurityProperties();
        props.setIssuer("https://idp.test/realms/custom");
        props.setInternalAudience("internal-aud");
        props.setDeveloperAudience("dev-aud");
        props.setOpenFinanceAudience("of-aud");
        props.setRequireClientBinding(false);
        props.setRequireMtlsHeaderBinding(true);
        props.setAllowedMeshSpiffePrincipals(Set.of("spiffe://cluster.local/ns/opf/sa/gateway"));
        props.setIdentityTypeClaimNames(List.of("custom_claim"));
        props.setInternalIdentityTypes(Set.of("OP"));
        props.setTppIdentityTypes(Set.of("TPP_CUSTOM"));
        props.setCustomerIdentityTypes(Set.of("CUST"));

        assertThat(props.getIssuer()).isEqualTo("https://idp.test/realms/custom");
        assertThat(props.getInternalAudience()).isEqualTo("internal-aud");
        assertThat(props.getDeveloperAudience()).isEqualTo("dev-aud");
        assertThat(props.getOpenFinanceAudience()).isEqualTo("of-aud");
        assertThat(props.isRequireClientBinding()).isFalse();
        assertThat(props.isRequireMtlsHeaderBinding()).isTrue();
        assertThat(props.getAllowedMeshSpiffePrincipals()).containsExactly("spiffe://cluster.local/ns/opf/sa/gateway");
        assertThat(props.getIdentityTypeClaimNames()).containsExactly("custom_claim");
        assertThat(props.getInternalIdentityTypes()).containsExactly("OP");
        assertThat(props.getTppIdentityTypes()).containsExactly("TPP_CUSTOM");
        assertThat(props.getCustomerIdentityTypes()).containsExactly("CUST");

        props.setIdentityTypeClaimNames(null);
        props.setAllowedMeshSpiffePrincipals(null);
        assertThat(props.getIdentityTypeClaimNames()).isEmpty();
        assertThat(props.getAllowedMeshSpiffePrincipals()).isEmpty();
    }

    @Test
    void mapsPartyProfileConsentTppApplicationDocumentsAndRepositoryAdapter() {
        Instant now = Instant.parse("2026-12-04T10:00:00Z");

        PartyProfileDocument profileDoc = new PartyProfileDocument(
                "party-1", "784-1990-1234567-1", "Amina Al Mansoori", "RETAIL", now
        );
        profileDoc.setId("party-2");
        profileDoc.setNationalId("784-1990-9999999-1");
        profileDoc.setFullName("Zayd Al Nahyan");
        profileDoc.setCustomerSegment("WEALTH");
        profileDoc.setUpdatedAt(now.plusSeconds(60));
        assertThat(profileDoc.getId()).isEqualTo("party-2");
        assertThat(profileDoc.getNationalId()).isEqualTo("784-1990-9999999-1");
        assertThat(profileDoc.getFullName()).isEqualTo("Zayd Al Nahyan");
        assertThat(profileDoc.getCustomerSegment()).isEqualTo("WEALTH");
        assertThat(profileDoc.getUpdatedAt()).isEqualTo(now.plusSeconds(60));
        assertThat(new PartyProfileDocument().getId()).isNull();

        PartyDataMongoRepository mongoRepo = mock(PartyDataMongoRepository.class);
        when(mongoRepo.findById("party-2")).thenReturn(Optional.of(profileDoc));
        PartyDataRepositoryAdapter adapter = new PartyDataRepositoryAdapter(mongoRepo);
        assertThat(adapter.findById("party-2")).contains(profileDoc);

        Consent consent = Consent.create("c-100", new ConsentScope(Set.of("accounts", "balances")), now, Duration.ofMinutes(10));
        ConsentDocument consentDoc = ConsentDocument.fromDomain(consent);
        consentDoc.setConsentId("c-200");
        consentDoc.setScopes(Set.of("payments"));
        consentDoc.setStatus(ConsentStatus.AUTHORISED.name());
        consentDoc.setCreatedAt(now);
        consentDoc.setExpiresAt(now.plusSeconds(600));
        consentDoc.setAuthorisedAt(now.plusSeconds(10));
        consentDoc.setRevokedAt(null);
        assertThat(consentDoc.getConsentId()).isEqualTo("c-200");
        assertThat(consentDoc.getScopes()).containsExactly("payments");
        assertThat(consentDoc.getStatus()).isEqualTo("AUTHORISED");
        assertThat(consentDoc.getCreatedAt()).isEqualTo(now);
        assertThat(consentDoc.getExpiresAt()).isEqualTo(now.plusSeconds(600));
        assertThat(consentDoc.getAuthorisedAt()).isEqualTo(now.plusSeconds(10));
        assertThat(consentDoc.getRevokedAt()).isNull();
        assertThat(consentDoc.toDomain().consentId()).isEqualTo("c-200");

        TppApplicationDocument emptyNested = new TppApplicationDocument();
        emptyNested.setApplicationId("tpp-2");
        emptyNested.setTppName("Beta");
        emptyNested.setRequestedScopes(Set.of("balances"));
        emptyNested.setRiskScore(42.0);
        emptyNested.setRiskRating(TppRiskRating.MEDIUM.name());
        emptyNested.setStatus(TppAdmissionStatus.REQUIRES_REVIEW.name());
        emptyNested.setReviewerDecision(TppReviewerDecision.NOT_REQUIRED.name());
        emptyNested.setReviewer("ops");
        emptyNested.setSubmittedAt(now);
        emptyNested.setDecidedAt(now);
        emptyNested.setProvisionedAt(null);
        emptyNested.setIdpProvider("keycloak");
        emptyNested.setClientId("client-2");
        TppApplicationDocument.EvidenceItem evDoc = new TppApplicationDocument.EvidenceItem();
        evDoc.setEvidenceType("AML");
        evDoc.setReference("doc://2");
        evDoc.setCapturedAt(now);
        emptyNested.setEvidence(List.of(evDoc));
        TppApplicationDocument.AuditEventItem auditDoc = new TppApplicationDocument.AuditEventItem();
        auditDoc.setEventType("REVIEW");
        auditDoc.setActor("ops");
        auditDoc.setNote("pending");
        auditDoc.setOccurredAt(now);
        emptyNested.setAuditTrail(List.of(auditDoc));

        assertThat(emptyNested.getApplicationId()).isEqualTo("tpp-2");
        assertThat(emptyNested.getTppName()).isEqualTo("Beta");
        assertThat(emptyNested.getRequestedScopes()).containsExactly("balances");
        assertThat(emptyNested.getRiskScore()).isEqualTo(42.0);
        assertThat(emptyNested.getRiskRating()).isEqualTo("MEDIUM");
        assertThat(emptyNested.getStatus()).isEqualTo("REQUIRES_REVIEW");
        assertThat(emptyNested.getReviewerDecision()).isEqualTo("NOT_REQUIRED");
        assertThat(emptyNested.getReviewer()).isEqualTo("ops");
        assertThat(emptyNested.getEvidence()).hasSize(1);
        assertThat(emptyNested.getAuditTrail()).hasSize(1);
        assertThat(emptyNested.getSubmittedAt()).isEqualTo(now);
        assertThat(emptyNested.getDecidedAt()).isEqualTo(now);
        assertThat(emptyNested.getProvisionedAt()).isNull();
        assertThat(emptyNested.getIdpProvider()).isEqualTo("keycloak");
        assertThat(emptyNested.getClientId()).isEqualTo("client-2");
        assertThat(emptyNested.toDomain().clientId()).isEqualTo("client-2");
    }
}
