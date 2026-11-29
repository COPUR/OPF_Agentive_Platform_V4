package com.xbank.opf.acl.domain.port.out;

import com.xbank.opf.acl.application.port.in.ProviderPaymentCommand;
import com.xbank.opf.acl.domain.model.ProviderPayment;

public interface BaaSProviderPaymentPort {
    ProviderPayment submitPayment(ProviderPaymentCommand command);
}
