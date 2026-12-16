package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ProvisionTppUseCase;
import com.xbank.opf.party.application.port.in.TppProvisioningCommand;
import com.xbank.opf.party.application.port.in.TppProvisioningResult;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.TppAdmissionStatus;
import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.model.TppEvidence;
import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.domain.port.out.IdpClientProvisioningPort;
import com.xbank.opf.party.domain.port.out.TppApplicationRepositoryPort;
import com.xbank.opf.party.domain.port.out.TppClientProvisioningRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TppProvisioningService implements ProvisionTppUseCase {
    private static final String APPLICATION_ID_PREFIX = "tpp-";

    private final TppApplicationRepositoryPort repository;
    private final IdpClientProvisioningPort idpClientProvisioningPort;
    private final Clock clock;

    @Autowired
    public TppProvisioningService(
            TppApplicationRepositoryPort repository,
            IdpClientProvisioningPort idpClientProvisioningPort
    ) {
        this(repository, idpClientProvisioningPort, Clock.systemUTC());
    }

    TppProvisioningService(
            TppApplicationRepositoryPort repository,
            IdpClientProvisioningPort idpClientProvisioningPort,
            Clock clock
    ) {
        this.repository = repository;
        this.idpClientProvisioningPort = idpClientProvisioningPort;
        this.clock = clock;
    }

    @Override
    public TppProvisioningResult provisionTpp(TppProvisioningCommand command) {
        Instant now = clock.instant();
        TppApplication application = TppApplication.submit(
                APPLICATION_ID_PREFIX + UUID.randomUUID(),
                command.tppName(),
                ConsentScope.parseOrDefault(command.requestedScopes()),
                command.normalizedRiskScore(),
                command.parsedReviewerDecision(),
                command.reviewer(),
                evidenceFrom(command, now),
                now
        );
        repository.save(application);

        if (application.status() != TppAdmissionStatus.APPROVED) {
            return new TppProvisioningResult(application, null);
        }

        IdpClient client = idpClientProvisioningPort.provisionClient(new TppClientProvisioningRequest(
                application.applicationId(),
                application.tppName(),
                application.requestedScope().asOAuthScope(),
                application.riskRating()
        ));
        TppApplication provisioned = application.provision(client, now);
        repository.save(provisioned);
        return new TppProvisioningResult(provisioned, client);
    }

    private List<TppEvidence> evidenceFrom(TppProvisioningCommand command, Instant now) {
        return command.evidence().stream()
                .map(item -> new TppEvidence(item.evidenceType(), item.reference(), now))
                .toList();
    }
}
