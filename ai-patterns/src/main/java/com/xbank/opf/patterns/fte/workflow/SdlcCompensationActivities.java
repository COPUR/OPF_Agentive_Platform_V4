package com.xbank.opf.patterns.fte.workflow;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/**
 * Compensating actions invoked via Temporal {@link io.temporal.workflow.Saga}
 * when downstream SDLC workflow activities fail after side effects occur.
 */
@ActivityInterface
public interface SdlcCompensationActivities {

    @ActivityMethod
    void compensateWorkflowStep(String stage, String artifactRef);
}
