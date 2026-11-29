package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.application.port.in.ProviderPaymentCommand;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderPayment;
import com.xbank.opf.acl.domain.port.out.BaaSProviderPaymentPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

@Component
public class BaaSProviderPaymentAdapter implements BaaSProviderPaymentPort {

    private static final Logger log = LoggerFactory.getLogger(BaaSProviderPaymentAdapter.class);
    private final Clock clock;

    public BaaSProviderPaymentAdapter(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public ProviderPayment submitPayment(ProviderPaymentCommand command) {
        if (command.sourceAccountId().startsWith("DENY") || command.destinationIban().startsWith("DENY")) {
            throw new BaaSProviderBusinessException(
                    "BAAS_PAYMENT_POLICY_REJECTED",
                    "BaaS provider rejected payment for business policy or insufficient funds"
            );
        }
        if (command.sourceAccountId().startsWith("TIMEOUT")) {
            throw new BaaSProviderTechnicalException(
                    "BAAS_PAYMENT_TIMEOUT",
                    "BaaS provider payment initiation API timed out"
            );
        }

        log.info(
                "acl_provider_payment_submit traceId={} interactionId={} epoch={} paymentId={} idempotencyKey={} currency={}",
                command.traceId(),
                command.interactionId(),
                command.epoch(),
                command.paymentId(),
                command.idempotencyKey(),
                command.currency()
        );
        return new ProviderPayment(
                command.paymentId(),
                "baas-pay-" + command.paymentId(),
                command.idempotencyKey(),
                command.sourceAccountId(),
                command.destinationIban(),
                command.amount(),
                command.currency(),
                "ACCEPTED_SETTLEMENT_IN_PROCESS",
                Instant.now(clock)
        );
    }
}
