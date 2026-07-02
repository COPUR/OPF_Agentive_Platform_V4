package com.xbank.opf.party.domain.port.out;

public interface IdpClientProvisioningPort {
    IdpClient provisionClient(TppClientProvisioningRequest request);
}
