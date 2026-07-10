package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.application.port.in.ProviderAccountQueryResult;
import com.xbank.opf.acl.application.port.in.QueryProviderAccountUseCase;
import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderAccount;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.domain.port.out.BaaSProviderAccountPort;
import com.xbank.opf.acl.domain.port.out.SilverCopyAccountPort;
import com.xbank.opf.acl.infrastructure.config.AclResilienceProperties;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

@Service
public class ProviderAccountQueryService implements QueryProviderAccountUseCase {

    private final BaaSProviderAccountPort providerAccountPort;
    private final SilverCopyAccountPort silverCopyAccountPort;
    private final AclAuditPort auditPort;
    private final AclResilienceProperties resilienceProperties;
    private final Clock clock;

    public ProviderAccountQueryService(
            BaaSProviderAccountPort providerAccountPort,
            SilverCopyAccountPort silverCopyAccountPort,
            AclAuditPort auditPort,
            AclResilienceProperties resilienceProperties,
            Clock clock
    ) {
        this.providerAccountPort = providerAccountPort;
        this.silverCopyAccountPort = silverCopyAccountPort;
        this.auditPort = auditPort;
        this.resilienceProperties = resilienceProperties;
        this.clock = clock;
    }

    @Override
    public ProviderAccountQueryResult queryAccount(ProviderAccountQueryCommand command) {
        try {
            ProviderAccount account = providerAccountPort.fetchAccount(command);
            AclEvidenceEvent evidence = AclEvidenceEvent.permitted(
                    command,
                    "BAAS_PROVIDER",
                    "Provider account lookup succeeded"
            );
            auditPort.record(evidence);
            return ProviderAccountQueryResult.permitted(account, evidence);
        } catch (BaaSProviderBusinessException exception) {
            AclEvidenceEvent evidence = AclEvidenceEvent.denied(
                    command,
                    exception.errorCode(),
                    exception.getMessage()
            );
            auditPort.record(evidence);
            return ProviderAccountQueryResult.businessRejected(
                    exception.errorCode(),
                    exception.getMessage(),
                    evidence
            );
        } catch (BaaSProviderTechnicalException exception) {
            return resolveTechnicalFailure(command, exception);
        }
    }

    private ProviderAccountQueryResult resolveTechnicalFailure(
            ProviderAccountQueryCommand command,
            BaaSProviderTechnicalException exception
    ) {
        Optional<ProviderAccount> fallback = Optional.empty();
        if (resilienceProperties.silverCopyFallbackEnabled()) {
            Instant notOlderThan = Instant.now(clock).minus(resilienceProperties.silverCopyMaxAge());
            fallback = silverCopyAccountPort.findFreshAccount(command.accountId(), notOlderThan);
        }

        if (fallback.isPresent()) {
            AclEvidenceEvent evidence = AclEvidenceEvent.fallback(
                    command,
                    exception.errorCode(),
                    "Fresh silver-copy fallback used"
            );
            auditPort.record(evidence);
            return ProviderAccountQueryResult.technicalFallback(fallback.get(), evidence);
        }

        AclEvidenceEvent evidence = AclEvidenceEvent.unavailable(
                command,
                exception.errorCode(),
                exception.getMessage()
        );
        auditPort.record(evidence);
        return ProviderAccountQueryResult.technicalUnavailable(
                exception.errorCode(),
                exception.getMessage(),
                evidence
        );
    }
}
