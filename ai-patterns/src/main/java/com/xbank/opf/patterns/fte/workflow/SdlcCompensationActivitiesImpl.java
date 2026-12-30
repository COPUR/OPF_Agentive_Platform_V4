package com.xbank.opf.patterns.fte.workflow;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Idempotent default Temporal compensation activity implementation for SDLC saga rollback.
 */
@Component
public class SdlcCompensationActivitiesImpl implements SdlcCompensationActivities {

    private static final Logger log = LoggerFactory.getLogger(SdlcCompensationActivitiesImpl.class);
    private final Set<String> compensatedKeys = ConcurrentHashMap.newKeySet();

    @Override
    public void compensateWorkflowStep(String stage, String artifactRef) {
        String key = (stage == null ? "unknown-stage" : stage) + ":" + (artifactRef == null ? "" : artifactRef);
        if (!compensatedKeys.add(key)) {
            log.info("Skipping duplicate Temporal saga compensation for {}", key);
            return;
        }
        log.warn("Executed Temporal saga compensation for stage={} artifactRef={}", stage, artifactRef);
    }

    public Set<String> getCompensatedKeys() {
        return Set.copyOf(compensatedKeys);
    }
}
