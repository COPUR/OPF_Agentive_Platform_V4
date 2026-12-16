package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.VrpBillPayment;
import com.xbank.opf.party.domain.model.VrpMandate;
import java.util.List;
import java.util.Optional;

public interface VrpRepositoryPort {
    VrpMandate saveMandate(VrpMandate mandate);

    boolean compareAndSetMandate(VrpMandate updated, long expectedVersion);

    Optional<VrpMandate> findMandateByConsentId(String consentId);

    VrpBillPayment savePayment(VrpBillPayment payment);

    boolean compareAndSetPayment(VrpBillPayment updated, long expectedVersion);

    Optional<VrpBillPayment> findPaymentById(String paymentId);

    Optional<VrpBillPayment> findPaymentByIdempotencyKey(String consentId, String idempotencyKey);

    List<VrpBillPayment> findPaymentsByConsent(String consentId, int limit);
}
