package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.CopMatchResult;

public interface ConfirmationOfPayeePort {

    CopMatchResult verifyPayee(String creditorName, String creditorIban);
}
