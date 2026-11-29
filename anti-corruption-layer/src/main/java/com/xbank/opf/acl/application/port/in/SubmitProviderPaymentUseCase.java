package com.xbank.opf.acl.application.port.in;

public interface SubmitProviderPaymentUseCase {
    ProviderPaymentResult submitPayment(ProviderPaymentCommand command);
}
