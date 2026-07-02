package com.xbank.opf.party.application.port.in;

public interface ProvisionTppUseCase {
    TppProvisioningResult provisionTpp(TppProvisioningCommand command);
}
