package com.xbank.opf.party.domain.model;

public class VrpPaymentNotFoundException extends RuntimeException {
    public VrpPaymentNotFoundException(String paymentId) {
        super("VRP payment not found: " + paymentId);
    }
}
