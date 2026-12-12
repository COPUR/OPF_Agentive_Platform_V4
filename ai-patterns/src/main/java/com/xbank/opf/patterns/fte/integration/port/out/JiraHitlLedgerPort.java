package com.xbank.opf.patterns.fte.integration.port.out;

import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;

public interface JiraHitlLedgerPort {
    JiraHitlLedgerResult recordHitlDecision(AgentIdentityProfile agentIdentity, String projectKey, String summary, String details);
}
