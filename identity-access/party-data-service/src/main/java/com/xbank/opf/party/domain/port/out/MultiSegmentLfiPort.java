package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for single-query multi-segment LFI directory discovery and segment-isolated account queries.
 */
public interface MultiSegmentLfiPort {

    record UpsertResult<T>(boolean duplicate, boolean conflict, T record) {
    }

    record BankTenantDirectorySnapshot(
            List<LfiSegmentTenant> activeTenants,
            Optional<SegmentedBankAccount> matchedAccount
    ) {
    }

    UpsertResult<LfiSegmentTenant> registerTenantIdempotently(
            String idempotencyKey,
            String payloadFingerprint,
            LfiSegmentTenant tenant,
            int maxTenantsPerLfi,
            int maxTotalTenants
    );

    Optional<LfiSegmentTenant> findActiveTenantForSegment(String lfiCode, LfiCustomerSegment segment);

    SegmentedBankAccount saveSegmentedAccount(SegmentedBankAccount account, int maxAccounts);

    UpsertResult<SegmentBoundConsent> saveSegmentConsentIdempotently(
            String idempotencyKey,
            String payloadFingerprint,
            SegmentBoundConsent consent,
            int maxConsents
    );

    Optional<SegmentBoundConsent> findConsentById(String consentId);

    BankTenantDirectorySnapshot findDirectoryAndAccountSnapshot(String lfiCode, String iban);

    List<SegmentedBankAccount> findAccountsForSegmentConsent(
            String lfiCode,
            String tenantId,
            LfiCustomerSegment segment,
            String psuId,
            int maxPageSize
    );

    long tenantCount();

    long totalHotPathReads();
}
