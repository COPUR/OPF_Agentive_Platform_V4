package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.TppLocalO3PrepareCommand;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationCommand;
import java.time.Instant;

/**
 * Outbound cryptographic port executing the three local Nebras O3 functions without external network calls.
 */
public interface TppLocalO3CryptoPort {

    record PreparedCryptoBundle(
            String pkceCodeChallenge,
            String encryptedPiiJwe,
            String parRequestObjectJwt,
            String clientAssertionJwt
    ) {
    }

    record CryptoVerificationOutcome(
            boolean encryptedPiiValid,
            boolean parRequestObjectValid,
            boolean clientAssertionValid,
            boolean audMatchesIssuer,
            boolean timeClaimsValid,
            boolean creditorIbanValid,
            boolean userAndTradingNameValid,
            String failureReason
    ) {
        public boolean allValid() {
            return encryptedPiiValid
                    && parRequestObjectValid
                    && clientAssertionValid
                    && audMatchesIssuer
                    && timeClaimsValid
                    && creditorIbanValid
                    && userAndTradingNameValid;
        }
    }

    PreparedCryptoBundle prepareAllLocalArtifacts(TppLocalO3PrepareCommand command, Instant now);

    CryptoVerificationOutcome verifyAllLocalArtifacts(TppLocalO3VerificationCommand command, Instant now);
}
