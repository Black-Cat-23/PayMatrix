package io.github.sye1321.paylab.provider;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class PaymentIntentTest {

    @Test
    void fingerprintIsDeterministic() {
        PaymentIntent intent1 = new PaymentIntent(new Money(5000, "USD"), new MerchantReference("order-99"));
        PaymentIntent intent2 = new PaymentIntent(new Money(5000, "USD"), new MerchantReference("order-99"));

        assertNotNull(intent1.fingerprint());
        assertEquals(intent1.fingerprint(), intent2.fingerprint());
        assertEquals(64, intent1.fingerprint().length()); // SHA-256 hex length
    }

    @Test
    void differentAmountProducesDifferentFingerprint() {
        PaymentIntent intent1 = new PaymentIntent(new Money(5000, "USD"), new MerchantReference("order-99"));
        PaymentIntent intent2 = new PaymentIntent(new Money(5001, "USD"), new MerchantReference("order-99"));

        assertNotEquals(intent1.fingerprint(), intent2.fingerprint());
    }

    @Test
    void differentCurrencyProducesDifferentFingerprint() {
        PaymentIntent intent1 = new PaymentIntent(new Money(5000, "USD"), new MerchantReference("order-99"));
        PaymentIntent intent2 = new PaymentIntent(new Money(5000, "EUR"), new MerchantReference("order-99"));

        assertNotEquals(intent1.fingerprint(), intent2.fingerprint());
    }

    @Test
    void differentReferenceProducesDifferentFingerprint() {
        PaymentIntent intent1 = new PaymentIntent(new Money(5000, "USD"), new MerchantReference("order-99"));
        PaymentIntent intent2 = new PaymentIntent(new Money(5000, "USD"), new MerchantReference("order-100"));

        assertNotEquals(intent1.fingerprint(), intent2.fingerprint());
    }
}

