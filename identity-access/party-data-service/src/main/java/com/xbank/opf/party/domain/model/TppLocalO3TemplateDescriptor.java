package com.xbank.opf.party.domain.model;

import java.util.List;
import java.util.Map;

/**
 * Published Nebras Postman local pre-request step template descriptor (OPF-142).
 */
public record TppLocalO3TemplateDescriptor(
        TppO3StepType stepType,
        String postmanStepName,
        String cryptographicProfile,
        List<String> requiredClaimsOrFields,
        Map<String, Object> bodyTemplate
) {
    public TppLocalO3TemplateDescriptor {
        requiredClaimsOrFields = requiredClaimsOrFields == null ? List.of() : List.copyOf(requiredClaimsOrFields);
        bodyTemplate = bodyTemplate == null ? Map.of() : Map.copyOf(bodyTemplate);
    }
}
