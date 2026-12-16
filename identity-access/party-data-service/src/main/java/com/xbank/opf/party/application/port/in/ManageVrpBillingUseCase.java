package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.VrpBillPayment;
import com.xbank.opf.party.domain.model.VrpMandate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Use case boundary for OF-J2 Bills and Subscriptions under Variable Recurring Payments (VRP).
 */
public interface ManageVrpBillingUseCase {

    VrpMandate registerMandate(
            String consentId,
            BigDecimal maxSinglePaymentAmount,
            BigDecimal periodicLimitAmount,
            String currency,
            Set<String> creditorAllowList
    );

    VrpMandate getMandate(String consentId);

    VrpBillPayment submitBillPayment(
            String consentId,
            String idempotencyKey,
            String creditorId,
            String billReference,
            BigDecimal amount,
            String currency
    );

    VrpBillPayment approveNewCreditorHitl(String paymentId, String operatorId);

    VrpBillPayment refundPayment(String consentId, String paymentId);

    VrpBillPayment disputePayment(String consentId, String paymentId, String reason);

    List<VrpBillPayment> listPayments(String consentId);
}
