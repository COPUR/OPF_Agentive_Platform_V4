package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.TppLocalO3Artifacts;
import com.xbank.opf.party.domain.model.TppLocalO3AuditRecord;
import com.xbank.opf.party.domain.model.TppLocalO3PrepareCommand;
import com.xbank.opf.party.domain.model.TppLocalO3TemplateDescriptor;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationCommand;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationResult;
import com.xbank.opf.party.domain.model.TppSandboxO3Policy;
import java.util.List;

/**
 * Hexagonal inbound use case for OPF's TPP sandbox local O3 functions replacing hosted O3 Utilities (OPF-142).
 */
public interface ManageTppSandboxLocalO3UseCase {

    TppSandboxO3Policy policy();

    TppLocalO3Artifacts prepareLocalO3Bundle(TppLocalO3PrepareCommand command);

    TppLocalO3VerificationResult verifyLocalO3Bundle(TppLocalO3VerificationCommand command);

    List<TppLocalO3Artifacts> listPreparations(int limit);

    List<TppLocalO3AuditRecord> getAuditTrail(int limit);

    boolean verifyAuditIntegrity();

    String currentAuditHeadHash();

    List<TppLocalO3TemplateDescriptor> describeLocalPostmanTemplates();
}
