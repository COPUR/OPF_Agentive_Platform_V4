package com.xbank.opf.patterns.fte.integration.port.out;

import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;

public interface SlackNotificationPort {
    SlackNotificationResult sendNotification(AgentIdentityProfile agentIdentity, String channel, String traceId, String message);
}
