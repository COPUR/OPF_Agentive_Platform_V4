package com.xbank.opf.patterns.fte.scrum.workflow;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ScrumCeremoniesActivitiesImplTest {

    @Test
    void dispatchesAllScrumCeremoniesAcrossRolesAndHandlesAgentErrors() {
        Set<AgentFteRole> seenRoles = EnumSet.noneOf(AgentFteRole.class);
        FteHarnessCoordinator coordinator = new FteHarnessCoordinator(null, null, null, null, null) {
            @Override
            public String dispatchTask(AgentFteRole role, String taskPrompt) {
                seenRoles.add(role);
                if (role == AgentFteRole.DEVSECOPS_ARCHITECT) {
                    throw new IllegalStateException("budget exceeded");
                }
                return role.name() + "_OK";
            }
        };

        ScrumCeremoniesActivitiesImpl activities = new ScrumCeremoniesActivitiesImpl(coordinator);

        String planning = activities.runSprintPlanning("US-101");
        assertEquals(EnumSet.allOf(AgentFteRole.class), seenRoles);
        assertTrue(planning.contains("BUSINESS_ARCHITECT Response:\nBUSINESS_ARCHITECT_OK"));
        assertTrue(planning.contains("DEVSECOPS_ARCHITECT Error:\nbudget exceeded"));

        String standup = activities.runDailyStandup("Close DoD gaps");
        assertTrue(standup.contains("AUTONOMOUS_INGESTION Response:"));

        String review = activities.runSprintReview("PR #1");
        assertTrue(review.contains("COMPLIANCE_VALIDATION Response:"));

        String retro = activities.runSprintRetrospective("DORA=elite");
        assertTrue(retro.contains("SRE_ARCHITECT Response:"));

        String report = activities.generateScrumReport(planning, standup, review, retro);
        assertTrue(report.contains("--- OPF SCRUM REPORT ---"));
        assertTrue(report.contains("1. SPRINT PLANNING:"));
        assertTrue(report.contains("4. SPRINT RETROSPECTIVE:"));
    }
}
