package io.github.sye1321.paylab.provider;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PaymentStateTransitionTest {

    @Test
    void paymentTransitionsCreatedToProcessingToSucceeded() {
        Payment payment = new Payment(
                new PaymentId("pay-1"),
                new PaymentIntent(new Money(100, "USD"), new MerchantReference("ref-1")),
                new IdempotencyKey("key-1")
        );

        assertEquals(PaymentStatus.CREATED, payment.status());

        payment.startProcessing();
        assertEquals(PaymentStatus.PROCESSING, payment.status());

        payment.succeed();
        assertEquals(PaymentStatus.SUCCEEDED, payment.status());
    }

    @Test
    void paymentTransitionsCreatedToProcessingToFailed() {
        Payment payment = new Payment(
                new PaymentId("pay-2"),
                new PaymentIntent(new Money(100, "USD"), new MerchantReference("ref-2")),
                new IdempotencyKey("key-2")
        );

        payment.startProcessing();
        payment.fail();
        assertEquals(PaymentStatus.FAILED, payment.status());
    }

    @Test
    void paymentRejectsInvalidDirectTransitions() {
        Payment payment = new Payment(
                new PaymentId("pay-3"),
                new PaymentIntent(new Money(100, "USD"), new MerchantReference("ref-3")),
                new IdempotencyKey("key-3")
        );

        // Cannot succeed directly from CREATED
        assertThrows(IllegalPaymentTransitionException.class, payment::succeed);

        // Cannot fail directly from CREATED
        assertThrows(IllegalPaymentTransitionException.class, payment::fail);

        payment.startProcessing();
        payment.succeed();

        // Terminal state cannot transition again
        assertThrows(IllegalPaymentTransitionException.class, payment::startProcessing);
        assertThrows(IllegalPaymentTransitionException.class, payment::fail);
    }
}

