package com.xbank.opf.party.infrastructure.adapter.out.security;

import com.xbank.opf.party.domain.model.SoftwareStatementAssertion;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import com.xbank.opf.party.domain.model.TrustFrameworkValidationException;
import com.xbank.opf.party.domain.port.out.SoftwareStatementVerifierPort;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * OPF-27 (OF-04): Deterministic dry-run Software Statement Assertion (SSA) verifier
 * for local/sandbox/CI verification without calling an external trust directory.
 * Format: {@code ssa-v1:<participantId>:<softwareId>:<COMMA_ROLES>:<VALID|EXPIRED|INVALID>}
 */
@Component
public class DryRunSoftwareStatementVerifierAdapter implements SoftwareStatementVerifierPort {

    @Override
    public SoftwareStatementAssertion verify(String rawSoftwareStatement, Instant now) {
        if (rawSoftwareStatement == null || rawSoftwareStatement.isBlank()) {
            throw new TrustFrameworkValidationException("softwareStatement is required");
        }
        String[] parts = rawSoftwareStatement.trim().split(":");
        if (parts.length != 5 || !"ssa-v1".equals(parts[0])) {
            throw new TrustFrameworkValidationException(
                    "Invalid Software Statement Assertion format (expected ssa-v1)");
        }
        String participantId = parts[1].trim();
        String softwareId = parts[2].trim();
        String rolesPart = parts[3].trim();
        String state = parts[4].trim();

        if (participantId.isBlank() || softwareId.isBlank() || rolesPart.isBlank()) {
            throw new TrustFrameworkValidationException("Malformed SSA claims");
        }

        Set<TrustFrameworkRole> roles = new LinkedHashSet<>();
        for (String r : Arrays.asList(rolesPart.split(","))) {
            roles.add(TrustFrameworkRole.parse(r));
        }

        boolean valid = "VALID".equalsIgnoreCase(state);
        boolean expired = "EXPIRED".equalsIgnoreCase(state);
        Instant expiresAt = expired ? now.minus(1, ChronoUnit.HOURS) : now.plus(24, ChronoUnit.HOURS);

        return new SoftwareStatementAssertion(
                "ssa-" + softwareId,
                participantId,
                softwareId,
                roles,
                "jwk-" + softwareId,
                valid,
                expired,
                now.minus(5, ChronoUnit.MINUTES),
                expiresAt
        );
    }
}
