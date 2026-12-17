package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.CopMatchResult;
import com.xbank.opf.party.domain.port.out.ConfirmationOfPayeePort;
import java.util.Locale;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryConfirmationOfPayeeAdapter implements ConfirmationOfPayeePort {

    @Override
    public CopMatchResult verifyPayee(String creditorName, String creditorIban) {
        if (creditorName == null || creditorName.isBlank() || creditorIban == null || creditorIban.isBlank()) {
            return CopMatchResult.NO_MATCH;
        }
        String normalizedIban = creditorIban.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        if (normalizedIban.length() < 15 || normalizedIban.startsWith("AE99")) {
            return CopMatchResult.NO_MATCH;
        }
        if (normalizedIban.startsWith("AE55")) {
            return CopMatchResult.CLOSE_MATCH;
        }
        return CopMatchResult.MATCH;
    }
}
