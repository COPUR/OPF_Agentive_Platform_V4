package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentEventsActionsUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentActionAugmentResult;
import com.xbank.opf.party.domain.model.ConsentActionValidationResult;
import com.xbank.opf.party.domain.model.ConsentEventException;
import com.xbank.opf.party.domain.model.ConsentEventException.ErrorCategory;
import com.xbank.opf.party.domain.model.ConsentEventRecord;
import com.xbank.opf.party.domain.model.ConsentLifecycleEventResult;
import com.xbank.opf.party.domain.model.ConsentLifecycleOutboxEvent;
import com.xbank.opf.party.domain.model.ConsentLifecycleState;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.port.out.ConsentEventsRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentEventsRepositoryPort.AugmentIdempotencyEntry;
import com.xbank.opf.party.domain.port.out.ConsentEventsRepositoryPort.EventDeduplicationEntry;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * OPF-71: Ozone Connect v2.1 consent actions (validate, augment) and consent lifecycle events (POST/PATCH)
 * with strict BIAN state transitions, idempotent event deduplication, and atomic evt.of.consent.v1 outbox emission.
 */
public class OzoneConnectConsentEventsService implements ManageConsentEventsActionsUseCase {

    private static final Map<String, Set<String>> SUPPORTED_PERMISSIONS = Map.of(
            "ACCOUNT_ACCESS", Set.of("ReadAccountsBasic", "ReadAccountsDetail", "ReadBalances", "ReadTransactionsBasic", "ReadTransactionsDetail"),
            "PAYMENT_INITIATION", Set.of("InitiatePayment", "ReadPaymentStatus"),
            "VRP", Set.of("ManageVrp", "InitiateVrpPayment"),
            "INSURANCE", Set.of("ReadInsurancePolicies", "RequestInsuranceQuote"),
            "FX", Set.of("InitiateFx", "ReadFxQuote")
    );
    private static final Set<String> SUPPORTED_CURRENCIES = Set.of("AED", "USD", "EUR", "GBP", "SAR");

    private final ConsentRepositoryPort consentRepository;
    private final ConsentEventsRepositoryPort eventsRepository;
    private final int maxItems;
    private final boolean enabled;
    private final Clock clock;

    public OzoneConnectConsentEventsService(
            ConsentRepositoryPort consentRepository,
            ConsentEventsRepositoryPort eventsRepository,
            int maxItems,
            boolean enabled
    ) {
        this(consentRepository, eventsRepository, maxItems, enabled, Clock.systemUTC());
    }

    public OzoneConnectConsentEventsService(
            ConsentRepositoryPort consentRepository,
            ConsentEventsRepositoryPort eventsRepository,
            int maxItems,
            boolean enabled,
            Clock clock
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.eventsRepository = Objects.requireNonNull(eventsRepository, "eventsRepository is required");
        this.maxItems = Math.max(1, maxItems);
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public ConsentActionValidationResult validateConsentAction(
            String consentId,
            String tppClientId,
            String consentType,
            List<String> permissions,
            Instant expirationDateTime,
            String currency
    ) {
        requireEnabled();
        String cid = requireNonBlank(consentId, "consentId is required");
        requireNonBlank(tppClientId, "tppClientId is required");
        String normType = requireNonBlank(consentType, "consentType is required").toUpperCase(Locale.ROOT);
        Instant now = clock.instant();

        Set<String> allowedPerms = SUPPORTED_PERMISSIONS.get(normType);
        if (allowedPerms == null) {
            return rejected(cid, "UNSUPPORTED_CONSENT_TYPE", "Unsupported consent type: " + normType, now);
        }
        if (permissions == null || permissions.isEmpty()) {
            return rejected(cid, "MISSING_PERMISSIONS", "At least one permission is required", now);
        }
        for (String perm : permissions) {
            if (perm == null || !allowedPerms.contains(perm.trim())) {
                return rejected(cid, "UNSUPPORTED_PERMISSION",
                        "Permission '" + perm + "' is unsupported for consentType " + normType, now);
            }
        }
        if (expirationDateTime != null && !expirationDateTime.isAfter(now)) {
            return rejected(cid, "CONSENT_EXPIRED", "Consent expirationDateTime must be in the future", now);
        }
        if (currency != null && !currency.isBlank()
                && !SUPPORTED_CURRENCIES.contains(currency.trim().toUpperCase(Locale.ROOT))) {
            return rejected(cid, "UNSUPPORTED_CURRENCY", "Unsupported currency: " + currency, now);
        }
        return new ConsentActionValidationResult(
                cid, true, "ACCEPTED", "SUPPORTED_CONSENT", "Consent satisfies LFI Ozone Connect v2.1 policy", now);
    }

    @Override
    public ConsentActionAugmentResult augmentConsentAction(
            String idempotencyKey,
            String consentId,
            String tppClientId,
            String customerId,
            String consentType,
            List<String> permissions,
            List<String> accountIds,
            Map<String, String> lfiMetadata
    ) {
        requireEnabled();
        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String cid = requireNonBlank(consentId, "consentId is required");
        String tpp = requireNonBlank(tppClientId, "tppClientId is required");
        String cust = requireNonBlank(customerId, "customerId is required");
        String normType = requireNonBlank(consentType, "consentType is required").toUpperCase(Locale.ROOT);
        List<String> perms = permissions == null ? List.of() : List.copyOf(permissions);
        List<String> accs = accountIds == null ? List.of() : List.copyOf(accountIds);

        ConsentActionValidationResult check = validateConsentAction(cid, tpp, normType, perms, null, null);
        if (!check.accepted()) {
            throw new ConsentEventException(check.reasonCode(), ErrorCategory.VALIDATION, check.reasonMessage());
        }

        String fp = "AUG|" + cid + "|" + tpp + "|" + cust + "|" + normType
                + "|" + String.join(",", perms) + "|" + String.join(",", accs);
        Optional<AugmentIdempotencyEntry> cached = eventsRepository.findAugmentIdempotency(idem);
        if (cached.isPresent()) {
            if (!cached.get().fingerprint().equals(fp)) {
                throw new ConsentEventException("CONSENT_EVENT_IDEMPOTENCY_CONFLICT", ErrorCategory.CONFLICT,
                        "Idempotency-Key conflict on POST /consent/action/augment: " + idem);
            }
            return cached.get().result();
        }

        Map<String, String> enriched = new LinkedHashMap<>();
        if (lfiMetadata != null) {
            enriched.putAll(lfiMetadata);
        }
        enriched.put("ozoneConnectVersion", "v2.1");
        enriched.put("augmentedBy", "party-data-service");

        ConsentActionAugmentResult result = new ConsentActionAugmentResult(
                cid, tpp, cust, normType, perms, accs, enriched, clock.instant());
        eventsRepository.saveAugmentIdempotency(new AugmentIdempotencyEntry(idem, fp, result));
        return result;
    }

    @Override
    public ConsentLifecycleEventResult postConsentEvent(
            String eventId,
            String consentId,
            String tppClientId,
            String consentType,
            String eventType,
            List<String> permissions,
            Instant expiresAt,
            String reason,
            Instant occurredAt
    ) {
        requireEnabled();
        String eid = requireNonBlank(eventId, "eventId is required");
        String cid = requireNonBlank(consentId, "consentId is required");
        String tpp = requireNonBlank(tppClientId, "tppClientId is required");
        String normType = requireNonBlank(consentType, "consentType is required").toUpperCase(Locale.ROOT);
        ConsentLifecycleState targetState = parseState(eventType);
        List<String> perms = permissions == null ? List.of() : List.copyOf(permissions);
        Instant now = occurredAt != null ? occurredAt : clock.instant();

        String fp = "POST|" + cid + "|" + tpp + "|" + normType + "|" + targetState.name()
                + "|" + String.join(",", perms) + "|" + (reason == null ? "" : reason);
        Optional<ConsentLifecycleEventResult> deduped = checkEventDeduplication(eid, fp);
        if (deduped.isPresent()) {
            return deduped.get();
        }

        if (targetState == ConsentLifecycleState.CREATED) {
            if (eventsRepository.countConsentRecords() >= maxItems && eventsRepository.findConsentRecord(cid).isEmpty()) {
                throw new ConsentEventException("CONSENT_EVENTS_LIMIT_EXCEEDED", ErrorCategory.LIMIT_EXCEEDED,
                        "Consent event store reached OPF_CONSENT_EVENTS_MAX_ITEMS limit: " + maxItems);
            }
            Instant effectiveExpiry = (expiresAt != null && expiresAt.isAfter(now))
                    ? expiresAt : now.plus(Duration.ofMinutes(15));
            ConsentEventRecord created = eventsRepository.saveConsentRecord(new ConsentEventRecord(
                    cid, tpp, normType, ConsentLifecycleState.CREATED, perms, effectiveExpiry, eid, reason, now));
            consentRepository.save(Consent.create(
                    cid, ConsentScope.parseRequired(mapToCoreScope(normType)), now, Duration.between(now, effectiveExpiry)));
            return emitAndRecordDeduplication(eid, fp, cid, null, created.state(), reason, now);
        }

        return applyTransition(eid, fp, cid, targetState, expiresAt, reason, now);
    }

    @Override
    public ConsentLifecycleEventResult patchConsentEvent(
            String eventId,
            String consentId,
            String eventType,
            Instant expiresAt,
            String reason,
            Instant occurredAt
    ) {
        requireEnabled();
        String eid = requireNonBlank(eventId, "eventId is required");
        String cid = requireNonBlank(consentId, "consentId is required");
        ConsentLifecycleState targetState = parseState(eventType);
        Instant now = occurredAt != null ? occurredAt : clock.instant();

        String fp = "PATCH|" + cid + "|" + targetState.name() + "|" + (expiresAt == null ? "" : expiresAt)
                + "|" + (reason == null ? "" : reason);
        Optional<ConsentLifecycleEventResult> deduped = checkEventDeduplication(eid, fp);
        if (deduped.isPresent()) {
            return deduped.get();
        }
        return applyTransition(eid, fp, cid, targetState, expiresAt, reason, now);
    }

    @Override
    public ConsentEventRecord getConsentRecord(String consentId) {
        requireEnabled();
        String cid = requireNonBlank(consentId, "consentId is required");
        return eventsRepository.findConsentRecord(cid)
                .orElseThrow(() -> new ConsentEventException("CONSENT_EVENT_NOT_FOUND", ErrorCategory.NOT_FOUND,
                        "Consent event record not found: " + cid));
    }

    @Override
    public List<ConsentLifecycleOutboxEvent> listOutboxEvents(int requestedLimit) {
        requireEnabled();
        int bounded = requestedLimit <= 0 ? maxItems : Math.min(requestedLimit, maxItems);
        return eventsRepository.listOutboxEvents(bounded);
    }

    private ConsentLifecycleEventResult applyTransition(
            String eventId,
            String fingerprint,
            String consentId,
            ConsentLifecycleState targetState,
            Instant expiresAt,
            String reason,
            Instant now
    ) {
        ConsentEventRecord existing = eventsRepository.findConsentRecord(consentId)
                .orElseThrow(() -> new ConsentEventException("CONSENT_EVENT_NOT_FOUND", ErrorCategory.NOT_FOUND,
                        "Consent event record not found: " + consentId));
        if (!existing.state().canTransitionTo(targetState)) {
            throw new ConsentEventException("CONSENT_EVENT_INVALID_TRANSITION", ErrorCategory.CONFLICT,
                    "Illegal consent lifecycle transition " + existing.state() + " -> " + targetState);
        }

        Instant nextExpiry = expiresAt != null ? expiresAt : existing.expiresAt();
        ConsentEventRecord updated = eventsRepository.saveConsentRecord(new ConsentEventRecord(
                existing.consentId(),
                existing.tppClientId(),
                existing.consentType(),
                targetState,
                existing.permissions(),
                nextExpiry,
                eventId,
                reason,
                now
        ));
        syncCoreConsentStatus(consentId, targetState, now);
        return emitAndRecordDeduplication(eventId, fingerprint, consentId, existing.state(), updated.state(), reason, now);
    }

    private void syncCoreConsentStatus(String consentId, ConsentLifecycleState targetState, Instant now) {
        consentRepository.findById(consentId).ifPresent(core -> {
            Consent next = switch (targetState) {
                case AUTHORISED -> core.authorize(now);
                case REVOKED, REJECTED -> core.revoke(now);
                case EXPIRED -> core.expireIfNeeded(core.expiresAt());
                case CREATED -> core;
            };
            consentRepository.save(next);
        });
    }

    private ConsentLifecycleEventResult emitAndRecordDeduplication(
            String eventId,
            String fingerprint,
            String consentId,
            ConsentLifecycleState previousState,
            ConsentLifecycleState newState,
            String reason,
            Instant now
    ) {
        String outboxId = "outbox-consent-" + UUID.randomUUID().toString().substring(0, 8);
        eventsRepository.saveOutboxEvent(new ConsentLifecycleOutboxEvent(
                outboxId,
                ConsentLifecycleOutboxEvent.TOPIC_CONSENT_V1,
                eventId,
                consentId,
                previousState,
                newState,
                reason,
                now
        ));
        ConsentLifecycleEventResult result = new ConsentLifecycleEventResult(
                eventId, consentId, newState, false, outboxId, now);
        eventsRepository.saveProcessedEvent(new EventDeduplicationEntry(eventId, fingerprint, result));
        return result;
    }

    private Optional<ConsentLifecycleEventResult> checkEventDeduplication(String eventId, String fingerprint) {
        Optional<EventDeduplicationEntry> found = eventsRepository.findProcessedEvent(eventId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        EventDeduplicationEntry entry = found.get();
        if (!entry.fingerprint().equals(fingerprint)) {
            throw new ConsentEventException("CONSENT_EVENT_DUPLICATE_CONFLICT", ErrorCategory.CONFLICT,
                    "Duplicate eventId received with conflicting payload: " + eventId);
        }
        ConsentLifecycleEventResult orig = entry.result();
        return Optional.of(new ConsentLifecycleEventResult(
                orig.eventId(), orig.consentId(), orig.state(), true, orig.outboxEventId(), orig.processedAt()));
    }

    private static ConsentLifecycleState parseState(String raw) {
        String norm = requireNonBlank(raw, "eventType is required").toUpperCase(Locale.ROOT);
        try {
            return ConsentLifecycleState.valueOf(norm);
        } catch (IllegalArgumentException ex) {
            throw new ConsentEventException("INVALID_CONSENT_EVENT_REQUEST", ErrorCategory.VALIDATION,
                    "Unsupported consent lifecycle eventType: " + norm);
        }
    }

    private static String mapToCoreScope(String consentType) {
        return switch (consentType) {
            case "PAYMENT_INITIATION", "VRP" -> "payments";
            case "INSURANCE" -> "insurance";
            case "FX" -> "fx";
            default -> "accounts balances";
        };
    }

    private static ConsentActionValidationResult rejected(String cid, String code, String msg, Instant now) {
        return new ConsentActionValidationResult(cid, false, "REJECTED", code, msg, now);
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new ConsentEventException("CONSENT_EVENTS_FEATURE_DISABLED", ErrorCategory.FEATURE_DISABLED,
                    "Ozone Connect consent events/actions are disabled via OPF_CONSENT_EVENTS_ENABLED kill switch");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new ConsentEventException("INVALID_CONSENT_EVENT_REQUEST", ErrorCategory.VALIDATION, message);
        }
        return value.trim();
    }
}
