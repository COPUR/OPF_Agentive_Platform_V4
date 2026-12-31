package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentedAccountsQueryResult;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import com.xbank.opf.party.domain.model.TenantDiscoveryResult;
import com.xbank.opf.party.domain.model.TenantRegistrationReceipt;
import java.util.Optional;

/**
 * Inbound port for OPF-76 UAE Open Finance v2.1 multi-segment LFI API Hub tenant discovery and isolation.
 */
public interface ManageMultiSegmentLfiUseCase {

    TenantRegistrationReceipt registerSegmentTenant(String idempotencyKey, LfiSegmentTenant tenant);

    SegmentedBankAccount registerSegmentedAccount(SegmentedBankAccount account);

    SegmentBoundConsent createSegmentConsent(
            String idempotencyKey,
            String lfiCode,
            LfiCustomerSegment segment,
            String psuId,
            String tppId
    );

    TenantDiscoveryResult discoverAccountTenant(
            String lfiCode,
            String iban,
            Optional<LfiCustomerSegment> segmentHint
    );

    SegmentedAccountsQueryResult queryAuthorisedSegmentAccounts(
            String consentId,
            String requestingTppId,
            Optional<LfiCustomerSegment> requestedSegmentOverride
    );
}
