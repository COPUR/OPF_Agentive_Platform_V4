package com.xbank.opf.party.infrastructure.adapter.out.messaging;

import com.xbank.opf.party.domain.port.out.WebhookTransportPort;
import java.net.URI;
import org.springframework.stereotype.Component;

/**
 * Dry-run HTTPS webhook dispatcher for sandbox and CI verification: succeeds for valid TPP
 * endpoints without external network egress and fails deterministically for `.unreachable.invalid`
 * test domains so retry and DLQ transitions execute deterministically.
 */
@Component
public class DryRunWebhookTransportAdapter implements WebhookTransportPort {

    @Override
    public DeliveryOutcome deliver(
            String callbackUrl,
            String signature,
            String ceId,
            String ceType,
            String traceparent,
            String payloadJson
    ) {
        String host = URI.create(callbackUrl).getHost();
        if (host != null && host.endsWith(".unreachable.invalid")) {
            return new DeliveryOutcome(false, 503, "Callback endpoint unreachable (dry-run transport)");
        }
        return new DeliveryOutcome(true, 202, "Accepted by dry-run TPP callback");
    }
}
