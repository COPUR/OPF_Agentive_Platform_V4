package com.xbank.opf.patterns.fte.integration.port.out;

import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;

import java.util.List;

public interface ConfluenceEvidencePort {
    ConfluencePublicationResult publishEvidencePack(
            AgentIdentityProfile agentIdentity,
            String spaceKey,
            String title,
            String traceId,
            List<String> artifactRefs,
            String summaryBody
    );
}
