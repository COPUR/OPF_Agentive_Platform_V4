package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.TrustFrameworkConflictException;
import com.xbank.opf.party.domain.model.TrustFrameworkFeatureDisabledException;
import com.xbank.opf.party.domain.model.TrustFrameworkLimitExceededException;
import com.xbank.opf.party.domain.model.TrustFrameworkNotFoundException;
import com.xbank.opf.party.domain.model.TrustFrameworkParticipant;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import com.xbank.opf.party.domain.model.TrustFrameworkRoleViolationException;
import com.xbank.opf.party.domain.model.TrustFrameworkValidationException;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTrustFrameworkRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.DryRunSoftwareStatementVerifierAdapter;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-04")})
class TrustFrameworkDcrServiceTest {

    private InMemoryTrustFrameworkRepositoryAdapter repo;
    private DryRunSoftwareStatementVerifierAdapter verifier;
    private TrustFrameworkDcrService service;

    @BeforeEach
    void setUp() {
        repo = new InMemoryTrustFrameworkRepositoryAdapter();
        verifier = new DryRunSoftwareStatementVerifierAdapter();
        service = new TrustFrameworkDcrService(repo, verifier, 5, true);
    }

    @Test
    void enforcesKillSwitchBoundsNonHttpsRedirectsAndParticipantStateGuards() {
        TrustFrameworkDcrService disabled = new TrustFrameworkDcrService(repo, verifier, 5, false);
        assertThatThrownBy(() -> disabled.listDirectoryParticipants())
                .isInstanceOf(TrustFrameworkFeatureDisabledException.class);

        // Non-HTTPS JWKS rejected
        assertThatThrownBy(() -> service.registerParticipant(
                "Bad Org", "AE-ADGM", "dir-bad-1", Set.of(TrustFrameworkRole.BDSP), "http://insecure.example/jwks"))
                .isInstanceOf(TrustFrameworkValidationException.class);

        TrustFrameworkParticipant p = service.registerParticipant(
                "Al Etihad Fintech", "AE-ADGM", "dir-good-1",
                Set.of(TrustFrameworkRole.BDSP, TrustFrameworkRole.INSURANCE),
                "https://bdsp.example/jwks.json");

        // Duplicate directoryId conflicts
        assertThatThrownBy(() -> service.registerParticipant(
                "Al Etihad Clone", "AE-ADGM", "dir-good-1",
                Set.of(TrustFrameworkRole.BDSP), "https://bdsp.example/jwks.json"))
                .isInstanceOf(TrustFrameworkConflictException.class);

        // Too many redirect URIs hits maxItems limit (422)
        String ssa = "ssa-v1:" + p.participantId() + ":sw-1:BDSP:VALID";
        assertThatThrownBy(() -> service.registerDynamicClient(
                "idem-lim-1",
                ssa,
                "Overflow Client",
                Set.of(TrustFrameworkRole.BDSP),
                Set.of("accounts:read"),
                List.of("https://a.ex/1", "https://a.ex/2", "https://a.ex/3",
                        "https://a.ex/4", "https://a.ex/5", "https://a.ex/6"),
                "tp-1"))
                .isInstanceOf(TrustFrameworkLimitExceededException.class);

        // Unknown client check throws 404
        assertThatThrownBy(() -> service.verifyClientRoleAccess("dcr-missing", TrustFrameworkRole.BDSP, "accounts:read"))
                .isInstanceOf(TrustFrameworkNotFoundException.class);

        // Idempotency conflict when reusing key with different payload
        service.registerDynamicClient(
                "idem-dup-1", ssa, "Client One",
                Set.of(TrustFrameworkRole.BDSP), Set.of("accounts:read"),
                List.of("https://bdsp.example/cb"), "tp-1");
        assertThatThrownBy(() -> service.registerDynamicClient(
                "idem-dup-1", ssa, "Client Modified",
                Set.of(TrustFrameworkRole.BDSP), Set.of("accounts:read"),
                List.of("https://bdsp.example/cb"), "tp-1"))
                .isInstanceOf(TrustFrameworkConflictException.class);

        // INSURANCE role mismatch rejected with 403 when claiming BSIP role not in directory/SSA
        assertThatThrownBy(() -> service.registerDynamicClient(
                "idem-role-mismatch", ssa, "Unauthorized BSIP",
                Set.of(TrustFrameworkRole.BSIP), Set.of("payments:write"),
                List.of("https://bdsp.example/cb"), "tp-2"))
                .isInstanceOf(TrustFrameworkRoleViolationException.class);

        assertThat(service.listOutboxEvents()).hasSize(1);
    }
}
