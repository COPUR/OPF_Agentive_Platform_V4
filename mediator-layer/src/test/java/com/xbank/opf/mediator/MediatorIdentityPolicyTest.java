package com.xbank.opf.mediator;

import com.xbank.opf.mediator.application.service.AgentWorkflowService;
import com.xbank.opf.mediator.domain.model.MediatorIdentityFamily;
import com.xbank.opf.mediator.domain.model.MediatorIdentityPolicy;
import com.xbank.opf.mediator.domain.model.UnauthorizedMediatorIdentityException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MediatorIdentityPolicyTest {

    private final AgentWorkflowService workflowService = new AgentWorkflowService();

    @Test
    void enforcesIdentitySeparationAcrossMediatorIntentFamilies() {
        // Internal orchestration intents allow LFI, INTERNAL_OPERATOR, AGENT_FTE and reject TPP/CUSTOMER
        assertTrue(workflowService.executeIntentWorkflow("PAYMENT_COMMAND", MediatorIdentityFamily.LFI)
                .startsWith("AGENT_WORKFLOW_INITIATED_"));
        assertTrue(workflowService.executeIntentWorkflow("PAYMENT_COMMAND", MediatorIdentityFamily.AGENT_FTE)
                .startsWith("AGENT_WORKFLOW_INITIATED_"));
        assertTrue(workflowService.executeIntentWorkflow("PAYMENT_COMMAND", MediatorIdentityFamily.INTERNAL_OPERATOR)
                .startsWith("AGENT_WORKFLOW_INITIATED_"));

        UnauthorizedMediatorIdentityException tppEx = assertThrows(
                UnauthorizedMediatorIdentityException.class,
                () -> workflowService.executeIntentWorkflow("PAYMENT_COMMAND", MediatorIdentityFamily.TPP)
        );
        assertEquals(MediatorIdentityFamily.TPP, tppEx.identityFamily());
        assertEquals("PAYMENT_COMMAND", tppEx.intentType());

        assertThrows(UnauthorizedMediatorIdentityException.class,
                () -> workflowService.executeIntentWorkflow("PAYMENT_COMMAND", MediatorIdentityFamily.CUSTOMER));

        // Customer SCA events allow CUSTOMER/LFI/INTERNAL_OPERATOR, reject TPP and AGENT_FTE
        assertTrue(workflowService.executeIntentWorkflow("CUSTOMER_SCA_EVENT", MediatorIdentityFamily.CUSTOMER)
                .startsWith("AGENT_WORKFLOW_INITIATED_"));
        assertThrows(UnauthorizedMediatorIdentityException.class,
                () -> workflowService.executeIntentWorkflow("CUSTOMER_SCA_EVENT", MediatorIdentityFamily.TPP));
        assertThrows(UnauthorizedMediatorIdentityException.class,
                () -> workflowService.executeIntentWorkflow("CUSTOMER_SCA_EVENT", MediatorIdentityFamily.AGENT_FTE));

        // TPP admission events allow TPP/AGENT_FTE/INTERNAL_OPERATOR, reject CUSTOMER
        assertTrue(workflowService.executeIntentWorkflow("TPP_ADMISSION_EVENT", MediatorIdentityFamily.TPP)
                .startsWith("AGENT_WORKFLOW_INITIATED_"));
        assertThrows(UnauthorizedMediatorIdentityException.class,
                () -> workflowService.executeIntentWorkflow("TPP_ADMISSION_EVENT", MediatorIdentityFamily.CUSTOMER));

        // HITL override allows ONLY INTERNAL_OPERATOR (blocks AGENT_FTE self-approval)
        assertTrue(workflowService.executeIntentWorkflow("HITL_OVERRIDE", MediatorIdentityFamily.INTERNAL_OPERATOR)
                .startsWith("AGENT_WORKFLOW_INITIATED_"));
        assertThrows(UnauthorizedMediatorIdentityException.class,
                () -> workflowService.executeIntentWorkflow("HITL_OVERRIDE", MediatorIdentityFamily.AGENT_FTE));

        // Missing identity or blank intent fail closed
        assertThrows(UnauthorizedMediatorIdentityException.class,
                () -> MediatorIdentityPolicy.assertAuthorized("PAYMENT_COMMAND", null));
        assertThrows(IllegalArgumentException.class,
                () -> MediatorIdentityPolicy.assertAuthorized(" ", MediatorIdentityFamily.LFI));

        // Default parsing helper coverage
        assertEquals(java.util.Optional.of(MediatorIdentityFamily.INTERNAL_OPERATOR), MediatorIdentityFamily.parse("internal-operator"));
        assertTrue(MediatorIdentityFamily.parse("unknown").isEmpty());
        assertTrue(MediatorIdentityFamily.parse(null).isEmpty());
    }
}
