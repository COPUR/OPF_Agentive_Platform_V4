package com.xbank.opf.party.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PaymentInitiationInputValidatorTest {

    @Test
    void enforcesPositiveMaxSingleAmountInConstructor() {
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationInputValidator(null));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationInputValidator(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationInputValidator(new BigDecimal("-1.00")));

        PaymentInitiationInputValidator custom = new PaymentInitiationInputValidator(new BigDecimal("500.00"));
        assertEquals(new BigDecimal("500.00"), custom.maxSingleAmount());

        PaymentInitiationInputValidator defaults = new PaymentInitiationInputValidator();
        assertEquals(PaymentInitiationInputValidator.DEFAULT_MAX_SINGLE_AMOUNT, defaults.maxSingleAmount());
    }

    @Test
    void validatesAllFailureModesAndAllowsNullInteractionIdAndValidIsoInputs() {
        PaymentInitiationInputValidator validator = new PaymentInitiationInputValidator(new BigDecimal("1000.00"));

        // Valid with null interactionId
        assertTrue(validator.validate(
                "consent-138", "idem-138", "AE070331234567890123456",
                new BigDecimal("1000.00"), "AED", null).isEmpty());

        // Non-alpha 3-char currency hits ISO_CURRENCY_PATTERN reject branch
        Optional<PaymentInitiationInputValidator.ValidationFailure> numericCurrency = validator.validate(
                "consent-138", "idem-138", "AE070331234567890123456",
                new BigDecimal("10.00"), "123", "ix-138");
        assertTrue(numericCurrency.isPresent());
        assertEquals("INVALID_CURRENCY_CODE", numericCurrency.orElseThrow().reasonCode());

        // Unknown 3-letter currency hits Currency.getInstance catch branch
        Optional<PaymentInitiationInputValidator.ValidationFailure> unknownCurrency = validator.validate(
                "consent-138", "idem-138", "AE070331234567890123456",
                new BigDecimal("10.00"), "ZZZ", "ix-138");
        assertTrue(unknownCurrency.isPresent());
        assertEquals("INVALID_CURRENCY_CODE", unknownCurrency.orElseThrow().reasonCode());

        // Exceeds custom ceiling
        Optional<PaymentInitiationInputValidator.ValidationFailure> overCap = validator.validate(
                "consent-138", "idem-138", "AE070331234567890123456",
                new BigDecimal("1000.01"), "AED", "ix-138");
        assertTrue(overCap.isPresent());
        assertEquals("AMOUNT_EXCEEDS_LIMIT", overCap.orElseThrow().reasonCode());

        // Exception badRequest flag defaults to false for 4-arg constructor and true when specified
        PaymentConsentBindingException forbiddenEx = new PaymentConsentBindingException("CODE", "msg", "aud-1", false);
        assertFalse(forbiddenEx.isBadRequest());
        PaymentConsentBindingException badReqEx = new PaymentConsentBindingException("CODE", "msg", "aud-2", false, true);
        assertTrue(badReqEx.isBadRequest());

        // Twelve-Factor Pisp properties getter/setter
        PartyModuleProperties props = new PartyModuleProperties();
        assertEquals(new BigDecimal("10000000.00"), props.getPisp().getMaxSingleAmount());
        props.getPisp().setMaxSingleAmount(new BigDecimal("250000.00"));
        assertEquals(new BigDecimal("250000.00"), props.getPisp().getMaxSingleAmount());
    }
}
