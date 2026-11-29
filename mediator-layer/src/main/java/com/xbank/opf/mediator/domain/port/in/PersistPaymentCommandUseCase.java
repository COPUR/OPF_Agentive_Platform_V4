package com.xbank.opf.mediator.domain.port.in;

import com.xbank.opf.mediator.domain.model.PaymentCommand;

import java.math.BigDecimal;

public interface PersistPaymentCommandUseCase {

    PaymentCommand persistPaymentCommand(SubmitPaymentCommand command);

    int dispatchPendingOutboxEvents();

    record SubmitPaymentCommand(
            String idempotencyKey,
            String sourceAccount,
            String targetAccount,
            BigDecimal amount,
            String currency,
            String traceId,
            long epoch
    ) {
    }
}
