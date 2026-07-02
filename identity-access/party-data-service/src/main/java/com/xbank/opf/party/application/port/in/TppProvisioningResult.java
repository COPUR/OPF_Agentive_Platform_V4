package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.port.out.IdpClient;

public record TppProvisioningResult(TppApplication application, IdpClient client) {
    public boolean credentialsIssued() {
        return client != null;
    }
}
