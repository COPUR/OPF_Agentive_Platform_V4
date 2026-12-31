package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.MultiSegmentLfiException;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import com.xbank.opf.party.domain.port.out.MultiSegmentLfiPort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Thread-safe bounded persistence adapter for OPF-76 multi-segment LFI tenant directory and segmented accounts.
 * Resolves multi-tenant directory + IBAN lookups in a single O(1) indexed snapshot read without N+1 queries.
 */
@Component
public class InMemoryMultiSegmentLfiAdapter implements MultiSegmentLfiPort {

    private record IdemEntry<T>(String fingerprint, T record) {
    }

    private final Object monitor = new Object();
    private final Map<String, Map<LfiCustomerSegment, LfiSegmentTenant>> tenantsByLfi = new LinkedHashMap<>();
    private final Map<String, IdemEntry<LfiSegmentTenant>> tenantIdem = new LinkedHashMap<>();
    private final Map<String, SegmentedBankAccount> accountsByLfiAndIban = new LinkedHashMap<>();
    private final Map<String, List<SegmentedBankAccount>> accountsByPartition = new LinkedHashMap<>();
    private final Map<String, SegmentBoundConsent> consentsById = new LinkedHashMap<>();
    private final Map<String, IdemEntry<SegmentBoundConsent>> consentIdem = new LinkedHashMap<>();
    private final AtomicLong hotPathReads = new AtomicLong(0L);
    private int totalTenants = 0;

    @Override
    public UpsertResult<LfiSegmentTenant> registerTenantIdempotently(
            String idempotencyKey,
            String payloadFingerprint,
            LfiSegmentTenant tenant,
            int maxTenantsPerLfi,
            int maxTotalTenants
    ) {
        synchronized (monitor) {
            IdemEntry<LfiSegmentTenant> existing = tenantIdem.get(idempotencyKey);
            if (existing != null) {
                if (!Objects.equals(existing.fingerprint(), payloadFingerprint)) {
                    return new UpsertResult<>(false, true, existing.record());
                }
                return new UpsertResult<>(true, false, existing.record());
            }
            Map<LfiCustomerSegment, LfiSegmentTenant> lfiMap =
                    tenantsByLfi.computeIfAbsent(tenant.lfiCode(), k -> new LinkedHashMap<>());
            boolean isNewSlot = !lfiMap.containsKey(tenant.segment());
            if (isNewSlot && lfiMap.size() >= maxTenantsPerLfi) {
                throw MultiSegmentLfiException.limitExceeded(
                        "MULTI_SEGMENT_CAPACITY_EXCEEDED",
                        "Maximum segment tenants per LFI reached: " + maxTenantsPerLfi
                );
            }
            if (isNewSlot && totalTenants >= maxTotalTenants) {
                throw MultiSegmentLfiException.limitExceeded(
                        "MULTI_SEGMENT_CAPACITY_EXCEEDED",
                        "Maximum total LFI segment tenants reached: " + maxTotalTenants
                );
            }
            lfiMap.put(tenant.segment(), tenant);
            if (isNewSlot) {
                totalTenants++;
            }
            tenantIdem.put(idempotencyKey, new IdemEntry<>(payloadFingerprint, tenant));
            return new UpsertResult<>(false, false, tenant);
        }
    }

    @Override
    public Optional<LfiSegmentTenant> findActiveTenantForSegment(String lfiCode, LfiCustomerSegment segment) {
        synchronized (monitor) {
            Map<LfiCustomerSegment, LfiSegmentTenant> lfiMap = tenantsByLfi.get(lfiCode);
            if (lfiMap == null) {
                return Optional.empty();
            }
            LfiSegmentTenant tenant = lfiMap.get(segment);
            return (tenant != null && tenant.active()) ? Optional.of(tenant) : Optional.empty();
        }
    }

    @Override
    public SegmentedBankAccount saveSegmentedAccount(SegmentedBankAccount account, int maxAccounts) {
        synchronized (monitor) {
            String lfiIbanKey = account.lfiCode() + "::" + account.iban();
            if (!accountsByLfiAndIban.containsKey(lfiIbanKey) && accountsByLfiAndIban.size() >= maxAccounts) {
                throw MultiSegmentLfiException.limitExceeded(
                        "MULTI_SEGMENT_CAPACITY_EXCEEDED",
                        "Maximum segmented accounts reached: " + maxAccounts
                );
            }
            accountsByLfiAndIban.put(lfiIbanKey, account);
            String partKey = partitionKey(account.lfiCode(), account.tenantId(), account.segment(), account.psuId());
            List<SegmentedBankAccount> list = accountsByPartition.computeIfAbsent(partKey, k -> new ArrayList<>());
            list.removeIf(a -> a.accountId().equals(account.accountId()));
            list.add(account);
            return account;
        }
    }

    @Override
    public UpsertResult<SegmentBoundConsent> saveSegmentConsentIdempotently(
            String idempotencyKey,
            String payloadFingerprint,
            SegmentBoundConsent consent,
            int maxConsents
    ) {
        synchronized (monitor) {
            IdemEntry<SegmentBoundConsent> existing = consentIdem.get(idempotencyKey);
            if (existing != null) {
                if (!Objects.equals(existing.fingerprint(), payloadFingerprint)) {
                    return new UpsertResult<>(false, true, existing.record());
                }
                return new UpsertResult<>(true, false, existing.record());
            }
            if (consentsById.size() >= maxConsents) {
                throw MultiSegmentLfiException.limitExceeded(
                        "MULTI_SEGMENT_CAPACITY_EXCEEDED",
                        "Maximum segment consents reached: " + maxConsents
                );
            }
            consentsById.put(consent.consentId(), consent);
            consentIdem.put(idempotencyKey, new IdemEntry<>(payloadFingerprint, consent));
            return new UpsertResult<>(false, false, consent);
        }
    }

    @Override
    public Optional<SegmentBoundConsent> findConsentById(String consentId) {
        synchronized (monitor) {
            return Optional.ofNullable(consentsById.get(consentId));
        }
    }

    @Override
    public BankTenantDirectorySnapshot findDirectoryAndAccountSnapshot(String lfiCode, String iban) {
        hotPathReads.incrementAndGet();
        synchronized (monitor) {
            Map<LfiCustomerSegment, LfiSegmentTenant> lfiMap = tenantsByLfi.get(lfiCode);
            if (lfiMap == null || lfiMap.isEmpty()) {
                return new BankTenantDirectorySnapshot(List.of(), Optional.empty());
            }
            List<LfiSegmentTenant> active = lfiMap.values().stream()
                    .filter(LfiSegmentTenant::active)
                    .toList();
            Optional<SegmentedBankAccount> matched =
                    Optional.ofNullable(accountsByLfiAndIban.get(lfiCode + "::" + iban));
            return new BankTenantDirectorySnapshot(active, matched);
        }
    }

    @Override
    public List<SegmentedBankAccount> findAccountsForSegmentConsent(
            String lfiCode,
            String tenantId,
            LfiCustomerSegment segment,
            String psuId,
            int maxPageSize
    ) {
        hotPathReads.incrementAndGet();
        synchronized (monitor) {
            String partKey = partitionKey(lfiCode, tenantId, segment, psuId);
            List<SegmentedBankAccount> list = accountsByPartition.get(partKey);
            if (list == null || list.isEmpty()) {
                return List.of();
            }
            int end = Math.min(list.size(), maxPageSize);
            return List.copyOf(list.subList(0, end));
        }
    }

    @Override
    public long tenantCount() {
        synchronized (monitor) {
            return totalTenants;
        }
    }

    @Override
    public long totalHotPathReads() {
        return hotPathReads.get();
    }

    private static String partitionKey(
            String lfiCode,
            String tenantId,
            LfiCustomerSegment segment,
            String psuId
    ) {
        return lfiCode + "::" + tenantId + "::" + segment.name() + "::" + psuId;
    }
}
