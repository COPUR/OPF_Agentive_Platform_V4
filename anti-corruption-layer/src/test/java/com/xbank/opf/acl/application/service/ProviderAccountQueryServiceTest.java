package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.application.port.in.ProviderAccountQueryStatus;
import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclEvidenceOutcome;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderAccount;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.domain.port.out.BaaSProviderAccountPort;
import com.xbank.opf.acl.domain.port.out.SilverCopyAccountPort;
import com.xbank.opf.acl.infrastructure.config.AclResilienceProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderAccountQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-10T05:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void permitsProviderAccountWhenBaaSProviderResponds() {
        AuditSpy audit = new AuditSpy();
        ProviderAccount account = ProviderAccount.currentAccount("ACC-1", "baas-ACC-1", "aed", NOW);
        ProviderAccountQueryService service = service(command -> account, noSilverCopy(), audit, true);

        var result = service.queryAccount(command("ACC-1"));

        assertEquals(ProviderAccountQueryStatus.PERMITTED, result.status());
        assertEquals(account, result.account());
        assertEquals(AclEvidenceOutcome.PERMITTED, audit.singleEvent().outcome());
        assertEquals(7, audit.singleEvent().traceContext().epoch());
    }

    @Test
    void rejectsBusinessExceptionWithoutUsingSilverCopy() {
        AuditSpy audit = new AuditSpy();
        SilverCopySpy silverCopy = new SilverCopySpy(Optional.of(
                ProviderAccount.currentAccount("DENY-1", "silver-DENY-1", "AED", NOW).asSilverCopy()
        ));
        ProviderAccountQueryService service = service(
                command -> {
                    throw new BaaSProviderBusinessException("CONSENT_SCOPE_DENIED", "Consent scope does not allow this account");
                },
                silverCopy,
                audit,
                true
        );

        var result = service.queryAccount(command("DENY-1"));

        assertEquals(ProviderAccountQueryStatus.BUSINESS_REJECTED, result.status());
        assertEquals("CONSENT_SCOPE_DENIED", result.errorCode());
        assertFalse(silverCopy.called);
        assertEquals(AclEvidenceOutcome.BUSINESS_REJECTED, audit.singleEvent().outcome());
    }

    @Test
    void returnsFreshSilverCopyForTechnicalException() {
        AuditSpy audit = new AuditSpy();
        ProviderAccount silver = ProviderAccount.currentAccount("TIMEOUT-1", "silver-TIMEOUT-1", "AED", NOW.minusSeconds(60)).asSilverCopy();
        ProviderAccountQueryService service = service(
                command -> {
                    throw new BaaSProviderTechnicalException("BAAS_PROVIDER_TIMEOUT", "Provider timeout");
                },
                new SilverCopySpy(Optional.of(silver)),
                audit,
                true
        );

        var result = service.queryAccount(command("TIMEOUT-1"));

        assertEquals(ProviderAccountQueryStatus.TECHNICAL_FALLBACK, result.status());
        assertTrue(result.account().silverCopy());
        assertEquals(AclEvidenceOutcome.TECHNICAL_FALLBACK, audit.singleEvent().outcome());
    }

    @Test
    void returnsUnavailableWhenTechnicalExceptionHasNoFreshSilverCopy() {
        AuditSpy audit = new AuditSpy();
        ProviderAccountQueryService service = service(
                command -> {
                    throw new BaaSProviderTechnicalException("BAAS_PROVIDER_TIMEOUT", "Provider timeout");
                },
                noSilverCopy(),
                audit,
                true
        );

        var result = service.queryAccount(command("TIMEOUT-2"));

        assertEquals(ProviderAccountQueryStatus.TECHNICAL_UNAVAILABLE, result.status());
        assertEquals("BAAS_PROVIDER_TIMEOUT", result.errorCode());
        assertEquals(AclEvidenceOutcome.TECHNICAL_UNAVAILABLE, audit.singleEvent().outcome());
    }

    @Test
    void commandRequiresTraceableIdentityAndEpoch() {
        assertThrows(IllegalArgumentException.class, () -> command(" "));
        assertThrows(IllegalArgumentException.class, () -> new ProviderAccountQueryCommand(
                "ACC-1",
                "CONS-1",
                "TPP-1",
                "INT-1",
                "trace-1",
                -1
        ));
    }

    private ProviderAccountQueryService service(
            BaaSProviderAccountPort provider,
            SilverCopyAccountPort silverCopy,
            AclAuditPort audit,
            boolean fallbackEnabled
    ) {
        return new ProviderAccountQueryService(
                provider,
                silverCopy,
                audit,
                new AclResilienceProperties(fallbackEnabled, Duration.ofMinutes(5), Duration.ofSeconds(1)),
                CLOCK
        );
    }

    private SilverCopyAccountPort noSilverCopy() {
        return (accountId, notOlderThan) -> Optional.empty();
    }

    private ProviderAccountQueryCommand command(String accountId) {
        return new ProviderAccountQueryCommand(
                accountId,
                "CONS-1",
                "TPP-1",
                "INT-1",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-00",
                7
        );
    }

    private static final class AuditSpy implements AclAuditPort {
        private final List<AclEvidenceEvent> events = new ArrayList<>();

        @Override
        public void record(AclEvidenceEvent event) {
            events.add(event);
        }

        private AclEvidenceEvent singleEvent() {
            assertEquals(1, events.size());
            return events.get(0);
        }
    }

    private static final class SilverCopySpy implements SilverCopyAccountPort {
        private final Optional<ProviderAccount> account;
        private boolean called;

        private SilverCopySpy(Optional<ProviderAccount> account) {
            this.account = account;
        }

        @Override
        public Optional<ProviderAccount> findFreshAccount(String accountId, Instant notOlderThan) {
            called = true;
            return account.filter(candidate -> candidate.accountId().equals(accountId))
                    .filter(candidate -> candidate.isFreshEnough(notOlderThan));
        }
    }
}
