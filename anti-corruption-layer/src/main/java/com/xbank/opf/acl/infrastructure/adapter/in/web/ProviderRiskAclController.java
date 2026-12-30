package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.application.port.in.EvaluateProviderRiskUseCase;
import com.xbank.opf.acl.application.port.in.ProviderRiskCommand;
import com.xbank.opf.acl.application.port.in.ProviderRiskResult;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/acl/v4/provider/risk")
public class ProviderRiskAclController {

    private final EvaluateProviderRiskUseCase evaluateRiskUseCase;

    public ProviderRiskAclController(EvaluateProviderRiskUseCase evaluateRiskUseCase) {
        this.evaluateRiskUseCase = evaluateRiskUseCase;
    }

    @PostMapping("/evaluate")
    public ResponseEntity<ProviderRiskResult> evaluateRisk(@RequestBody ProviderRiskCommand command) {
        ProviderRiskResult result = evaluateRiskUseCase.evaluateRisk(command);
        return ResponseEntity.status(AclSliceHttpStatus.from(result.status())).body(result);
    }
}
