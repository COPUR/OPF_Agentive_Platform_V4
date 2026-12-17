package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.SoftwareStatementAssertion;
import java.time.Instant;

public interface SoftwareStatementVerifierPort {
    SoftwareStatementAssertion verify(String rawSoftwareStatement, Instant now);
}
