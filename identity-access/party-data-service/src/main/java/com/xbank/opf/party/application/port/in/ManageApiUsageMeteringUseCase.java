package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.MeteringIngestionReceipt;
import com.xbank.opf.party.domain.model.TppUsageBillingReport;
import java.util.Optional;

/**
 * Inbound port for OPF-74 UAE Open Finance v2.1 API usage metering, commercial pricing, and TPP billing reports.
 */
public interface ManageApiUsageMeteringUseCase {

    MeteringIngestionReceipt recordCompletedCall(ApiCallUsageEvent event);

    int flushAsyncAggregation();

    TppUsageBillingReport generateBillingReport(String billingPeriod, Optional<String> tppIdFilter);
}
