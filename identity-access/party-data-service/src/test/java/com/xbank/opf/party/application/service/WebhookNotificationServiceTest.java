package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.WebhookDelivery;
import com.xbank.opf.party.domain.model.WebhookDeliveryStatus;
import com.xbank.opf.party.domain.model.WebhookFeatureDisabledException;
import com.xbank.opf.party.domain.model.WebhookIdempotencyConflictException;
import com.xbank.opf.party.domain.model.WebhookLimitExceededException;
import com.xbank.opf.party.domain.model.WebhookNotFoundException;
import com.xbank.opf.party.domain.model.WebhookStateConflictException;
import com.xbank.opf.party.domain.model.WebhookSubscription;
import com.xbank.opf.party.domain.port.out.WebhookRepositoryPort;
import com.xbank.opf.party.domain.port.out.WebhookTransportPort;
import com.xbank.opf.party.infrastructure.adapter.out.messaging.DryRunWebhookTransportAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryWebhookRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.HmacWebhookSignerAdapter;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-21")})
class WebhookNotificationServiceTest {

    private ConsentManagementService consentService;
    private InMemoryWebhookRepositoryAdapter repo;
    private HmacWebhookSignerAdapter signer;
    private DryRunWebhookTransportAdapter transport;
    private WebhookNotificationService service;
    private String authorizedConsentId;

    @BeforeEach
    void setUp() {
        consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        repo = new InMemoryWebhookRepositoryAdapter();
        signer = new HmacWebhookSignerAdapter();
        transport = new DryRunWebhookTransportAdapter();
        service = new WebhookNotificationService(consentService, repo, signer, transport, 10, 3, true);

        var consent = consentService.createConsent("webhooks", Duration.ofMinutes(15));
        authorizedConsentId = consentService.authorizeConsent(consent.consentId()).consentId();
    }

    @Test
    void enforcesKillSwitchEventTypeCapIdempotencyAndUnsubscribedEventGuard() {
        WebhookNotificationService disabled = new WebhookNotificationService(
                consentService, repo, signer, transport, 10, 3, false);
        assertThatThrownBy(() -> disabled.listSubscriptions(authorizedConsentId))
                .isInstanceOf(WebhookFeatureDisabledException.class);

        assertThatThrownBy(() -> new WebhookNotificationService(
                consentService, repo, signer, transport, 0, 3, true))
                .isInstanceOf(IllegalArgumentException.class);

        WebhookNotificationService oneEventCap = new WebhookNotificationService(
                consentService, repo, signer, transport, 1, 3, true);
        assertThatThrownBy(() -> oneEventCap.registerSubscription(
                authorizedConsentId, "k-cap", "https://tpp.xbank.test/hook",
                List.of("ae.opf.consent.revoked.v1", "ae.opf.insurance.policy.issued.v1"), "hmac-1"))
                .isInstanceOf(WebhookLimitExceededException.class);

        WebhookSubscription sub = service.registerSubscription(
                authorizedConsentId, "k-sub-1", "https://tpp.xbank.test/hook",
                List.of("ae.opf.consent.revoked.v1"), "hmac-1");
        assertThatThrownBy(() -> service.registerSubscription(
                authorizedConsentId, "k-sub-1", "https://other.xbank.test/hook",
                List.of("ae.opf.consent.revoked.v1"), "hmac-1"))
                .isInstanceOf(WebhookIdempotencyConflictException.class);

        // Unsubscribed event type refused
        assertThatThrownBy(() -> service.dispatchEvent(
                sub.subscriptionId(), "ce-1", "ae.opf.fx.remittance.settled.v1",
                authorizedConsentId, null, "{\"ok\":true}"))
                .isInstanceOf(WebhookStateConflictException.class);
    }

    @Test
    void enforcesCasRetryTransitionsTerminalDlqAndEventIdIdempotency() {
        WebhookSubscription sub = service.registerSubscription(
                authorizedConsentId, "k-fail-1", "https://dead.tpp.unreachable.invalid/hook",
                List.of("ae.opf.consent.revoked.v1"), "hmac-1");

        WebhookDelivery d1 = service.dispatchEvent(
                sub.subscriptionId(), "ce-dlq-1", "ae.opf.consent.revoked.v1",
                authorizedConsentId, null, "{\"revoked\":true}");
        assertThat(d1.status()).isEqualTo(WebhookDeliveryStatus.RETRY_SCHEDULED);

        // Duplicate ceId returns existing delivery idempotently
        WebhookDelivery d1Replay = service.dispatchEvent(
                sub.subscriptionId(), "ce-dlq-1", "ae.opf.consent.revoked.v1",
                authorizedConsentId, null, "{\"revoked\":true}");
        assertThat(d1Replay.deliveryId()).isEqualTo(d1.deliveryId());

        // Optimistic CAS race blocks concurrent retry
        InMemoryWebhookRepositoryAdapter realRepo = new InMemoryWebhookRepositoryAdapter();
        WebhookRepositoryPort racingRepo = new WebhookRepositoryPort() {
            @Override
            public WebhookSubscription saveSubscription(WebhookSubscription s) {
                return realRepo.saveSubscription(s);
            }

            @Override
            public Optional<WebhookSubscription> findSubscriptionById(String id) {
                return realRepo.findSubscriptionById(id);
            }

            @Override
            public Optional<WebhookSubscription> findSubscriptionByIdempotencyKey(String cId, String key) {
                return realRepo.findSubscriptionByIdempotencyKey(cId, key);
            }

            @Override
            public List<WebhookSubscription> findSubscriptionsByConsent(String cId, int limit) {
                return realRepo.findSubscriptionsByConsent(cId, limit);
            }

            @Override
            public WebhookDelivery saveDelivery(WebhookDelivery d) {
                return realRepo.saveDelivery(d);
            }

            @Override
            public boolean compareAndSetDelivery(WebhookDelivery updated, long expectedVersion) {
                realRepo.findDeliveryById(updated.deliveryId()).ifPresent(current ->
                        realRepo.saveDelivery(new WebhookDelivery(
                                current.deliveryId(), current.subscriptionId(), current.consentId(),
                                current.ceId(), current.ceType(), current.traceparent(),
                                current.mandateId(), current.payloadJson(), current.hmacSignature(),
                                current.status(), current.attemptCount(), current.lastHttpStatus(),
                                current.lastError(), current.nextRetryAt(), current.version() + 99,
                                current.createdAt(), current.updatedAt())));
                return realRepo.compareAndSetDelivery(updated, expectedVersion);
            }

            @Override
            public Optional<WebhookDelivery> findDeliveryById(String id) {
                return realRepo.findDeliveryById(id);
            }

            @Override
            public Optional<WebhookDelivery> findDeliveryByCeId(String sId, String ceId) {
                return realRepo.findDeliveryByCeId(sId, ceId);
            }

            @Override
            public List<WebhookDelivery> findDeliveriesByConsent(String cId, int limit) {
                return realRepo.findDeliveriesByConsent(cId, limit);
            }
        };
        WebhookNotificationService racingService = new WebhookNotificationService(
                consentService, racingRepo, signer, transport, 10, 3, true);
        WebhookSubscription raceSub = racingService.registerSubscription(
                authorizedConsentId, "k-r", "https://dead.tpp.unreachable.invalid/hook",
                List.of("ae.opf.consent.revoked.v1"), "hmac-1");
        WebhookDelivery raceDelivery = racingService.dispatchEvent(
                raceSub.subscriptionId(), "ce-r-1", "ae.opf.consent.revoked.v1",
                authorizedConsentId, null, "{\"revoked\":true}");
        assertThatThrownBy(() -> racingService.retryDelivery(raceDelivery.deliveryId()))
                .isInstanceOf(WebhookStateConflictException.class);

        // Exhaust retries to DEAD_LETTER then verify terminal retry rejected before invoking transport
        AtomicInteger transportCalls = new AtomicInteger();
        WebhookTransportPort countingTransport = (callbackUrl, sig, ceId, ceType, tp, payload) -> {
            transportCalls.incrementAndGet();
            return transport.deliver(callbackUrl, sig, ceId, ceType, tp, payload);
        };
        WebhookNotificationService countingService = new WebhookNotificationService(
                consentService, repo, signer, countingTransport, 10, 3, true);

        countingService.retryDelivery(d1.deliveryId());
        WebhookDelivery dlq = countingService.retryDelivery(d1.deliveryId());
        assertThat(dlq.status()).isEqualTo(WebhookDeliveryStatus.DEAD_LETTER);
        int callsAtDlq = transportCalls.get();
        assertThat(callsAtDlq).isEqualTo(2);

        assertThatThrownBy(() -> countingService.retryDelivery(d1.deliveryId()))
                .isInstanceOf(WebhookStateConflictException.class);
        assertThat(transportCalls.get()).isEqualTo(callsAtDlq);

        // Retrying an already-DELIVERED webhook also short-circuits before transport
        WebhookSubscription okSub = countingService.registerSubscription(
                authorizedConsentId, "k-ok-1", "https://tpp.example.com/hook",
                List.of("ae.opf.consent.revoked.v1"), "hmac-1");
        WebhookDelivery okDelivery = countingService.dispatchEvent(
                okSub.subscriptionId(), "ce-ok-1", "ae.opf.consent.revoked.v1",
                authorizedConsentId, null, "{\"ok\":true}");
        assertThat(okDelivery.status()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
        int callsAfterOk = transportCalls.get();
        assertThatThrownBy(() -> countingService.retryDelivery(okDelivery.deliveryId()))
                .isInstanceOf(WebhookStateConflictException.class);
        assertThat(transportCalls.get()).isEqualTo(callsAfterOk);

        assertThatThrownBy(() -> countingService.retryDelivery("deliv-missing"))
                .isInstanceOf(WebhookNotFoundException.class);
    }
}
