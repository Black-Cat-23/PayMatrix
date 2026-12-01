package io.github.sye1321.paylab.provider;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.sye1321.paylab.run.JdbcRunEventStore;
import io.github.sye1321.paylab.run.JdbcTestRunStore;
import io.github.sye1321.paylab.run.RunEvent;
import io.github.sye1321.paylab.run.RunEventType;
import io.github.sye1321.paylab.run.ScenarioId;
import io.github.sye1321.paylab.run.TestRun;
import io.github.sye1321.paylab.run.TestRunId;
import io.github.sye1321.paylab.webhook.JdbcWebhookStore;
import io.github.sye1321.paylab.webhook.SignatureMode;
import io.github.sye1321.paylab.webhook.WebhookEvent;
import io.github.sye1321.paylab.webhook.WebhookEventType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentController Scenario Fault Injection & Idempotency Lifecycle Tests")
class PaymentControllerLifecycleTest {

    @Mock
    private JdbcProviderPaymentStore paymentStore;

    @Mock
    private JdbcTestRunStore testRunStore;

    @Mock
    private JdbcRunEventStore runEvents;

    @Mock
    private JdbcWebhookStore webhookStore;

    private PaymentController controller;

    @BeforeEach
    void setUp() {
        controller = new PaymentController(paymentStore, testRunStore, runEvents, webhookStore);
    }

    @Test
    @DisplayName("ASYNC_SUCCESS: Creates payment, transitions to SUCCEEDED, commits, and schedules 1 valid webhook")
    void asyncSuccessFlow() {
        UUID runUuid = UUID.randomUUID();
        TestRunId runId = new TestRunId(runUuid);
        TestRun run = new TestRun(runId, ScenarioId.ASYNC_SUCCESS, 1, Instant.now(), "http://localhost:8081/cb", null, null);
        when(testRunStore.requireOpen(runId)).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("order-key-1");
        PaymentId paymentId = new PaymentId("pay-uuid-101");
        PaymentIntent intent = new PaymentIntent(new Money(1500, "USD"), new MerchantReference("cart-1"));
        Payment payment = new Payment(paymentId, intent, key);

        when(paymentStore.createOrResolve(eq(runId), eq(key), any(PaymentIntent.class)))
                .thenReturn(new PaymentCreationResult(payment, true));
        when(paymentStore.markSucceeded(paymentId)).thenReturn(payment);
        when(webhookStore.insertEventAndDelivery(any(), eq(1), eq(0), eq(SignatureMode.VALID), any()))
                .thenReturn(true);

        PaymentController.CreatePaymentRequest request = new PaymentController.CreatePaymentRequest(
                runUuid, "order-key-1", 1500, "USD", "cart-1"
        );

        ResponseEntity<?> response = controller.createPayment(request, null, null);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertTrue(response.getBody() instanceof PaymentController.PaymentResponse);

        verify(runEvents).appendMerchantRequestObserved(eq(runId), eq(key), eq(intent.fingerprint()));
        verify(runEvents).appendPaymentRequestResolved(eq(runId), eq(key), eq(intent.fingerprint()), eq(paymentId));
        verify(paymentStore).startProcessing(paymentId);
        verify(paymentStore).markSucceeded(paymentId);
        verify(runEvents).appendPaymentCommitted(eq(runId), eq(paymentId));
        verify(webhookStore).insertEventAndDelivery(any(WebhookEvent.class), eq(1), eq(0), eq(SignatureMode.VALID), any(Instant.class));
        verify(runEvents).appendWebhookScheduled(eq(runId), any(UUID.class));
    }

    @Test
    @DisplayName("SAME_KEY_RETRY: Resolves existing payment without duplicating state or scheduling webhooks")
    void sameKeyReplayDoesNotDuplicateCommit() {
        UUID runUuid = UUID.randomUUID();
        TestRunId runId = new TestRunId(runUuid);
        TestRun run = new TestRun(runId, ScenarioId.SAME_KEY_RETRY, 1, Instant.now(), null, null, null);
        when(testRunStore.requireOpen(runId)).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("replay-key");
        PaymentId paymentId = new PaymentId("pay-uuid-existing");
        PaymentIntent intent = new PaymentIntent(new Money(2000, "EUR"), new MerchantReference("cart-2"));
        Payment payment = new Payment(paymentId, intent, key);
        payment.startProcessing();
        payment.succeed();

        when(paymentStore.createOrResolve(eq(runId), eq(key), any(PaymentIntent.class)))
                .thenReturn(new PaymentCreationResult(payment, false)); // created = false

        PaymentController.CreatePaymentRequest request = new PaymentController.CreatePaymentRequest(
                runUuid, "replay-key", 2000, "EUR", "cart-2"
        );

        ResponseEntity<?> response = controller.createPayment(request, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(paymentStore, never()).startProcessing(any());
        verify(paymentStore, never()).markSucceeded(any());
        verify(runEvents, never()).appendPaymentCommitted(any(), any());
        verify(webhookStore, never()).insertEventAndDelivery(any(), anyInt(), anyInt(), any(), any());
    }

    @Test
    @DisplayName("DUPLICATE_WEBHOOK: Schedules delivery with target count of 2")
    void duplicateWebhookSchedulesTargetCountTwo() {
        UUID runUuid = UUID.randomUUID();
        TestRunId runId = new TestRunId(runUuid);
        TestRun run = new TestRun(runId, ScenarioId.DUPLICATE_WEBHOOK, 1, Instant.now(), "http://localhost:8081/cb", null, null);
        when(testRunStore.requireOpen(runId)).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("dup-key");
        PaymentId paymentId = new PaymentId("pay-uuid-dup");
        PaymentIntent intent = new PaymentIntent(new Money(3000, "GBP"), new MerchantReference("cart-3"));
        Payment payment = new Payment(paymentId, intent, key);

        when(paymentStore.createOrResolve(eq(runId), eq(key), any(PaymentIntent.class)))
                .thenReturn(new PaymentCreationResult(payment, true));
        when(paymentStore.markSucceeded(paymentId)).thenReturn(payment);

        PaymentController.CreatePaymentRequest request = new PaymentController.CreatePaymentRequest(
                runUuid, "dup-key", 3000, "GBP", "cart-3"
        );

        controller.createPayment(request, null, null);

        // Verify target_delivery_count = 2
        verify(webhookStore).insertEventAndDelivery(any(), eq(2), eq(0), eq(SignatureMode.VALID), any());
    }

    @Test
    @DisplayName("INVALID_SIGNATURE: Schedules delivery with SignatureMode.INVALID")
    void invalidSignatureScenarioSchedulesCorruptedSignatureMode() {
        UUID runUuid = UUID.randomUUID();
        TestRunId runId = new TestRunId(runUuid);
        TestRun run = new TestRun(runId, ScenarioId.INVALID_SIGNATURE, 1, Instant.now(), "http://localhost:8081/cb", null, null);
        when(testRunStore.requireOpen(runId)).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("invalid-sig-key");
        PaymentId paymentId = new PaymentId("pay-uuid-invalid-sig");
        PaymentIntent intent = new PaymentIntent(new Money(4000, "USD"), new MerchantReference("cart-4"));
        Payment payment = new Payment(paymentId, intent, key);

        when(paymentStore.createOrResolve(eq(runId), eq(key), any(PaymentIntent.class)))
                .thenReturn(new PaymentCreationResult(payment, true));
        when(paymentStore.markSucceeded(paymentId)).thenReturn(payment);

        PaymentController.CreatePaymentRequest request = new PaymentController.CreatePaymentRequest(
                runUuid, "invalid-sig-key", 4000, "USD", "cart-4"
        );

        controller.createPayment(request, null, null);

        // Verify SignatureMode.INVALID
        verify(webhookStore).insertEventAndDelivery(any(), eq(1), eq(0), eq(SignatureMode.INVALID), any());
    }

    @Test
    @DisplayName("WEBHOOK_RETRY: Schedules delivery with max failure retry allowance of 1")
    void webhookRetryScenarioSchedulesRetryAllowance() {
        UUID runUuid = UUID.randomUUID();
        TestRunId runId = new TestRunId(runUuid);
        TestRun run = new TestRun(runId, ScenarioId.WEBHOOK_RETRY, 1, Instant.now(), "http://localhost:8081/cb", null, null);
        when(testRunStore.requireOpen(runId)).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("retry-key");
        PaymentId paymentId = new PaymentId("pay-uuid-retry");
        PaymentIntent intent = new PaymentIntent(new Money(5000, "USD"), new MerchantReference("cart-5"));
        Payment payment = new Payment(paymentId, intent, key);

        when(paymentStore.createOrResolve(eq(runId), eq(key), any(PaymentIntent.class)))
                .thenReturn(new PaymentCreationResult(payment, true));
        when(paymentStore.markSucceeded(paymentId)).thenReturn(payment);

        PaymentController.CreatePaymentRequest request = new PaymentController.CreatePaymentRequest(
                runUuid, "retry-key", 5000, "USD", "cart-5"
        );

        controller.createPayment(request, null, null);

        // Verify target count = 1, max retries = 1
        verify(webhookStore).insertEventAndDelivery(any(), eq(1), eq(1), eq(SignatureMode.VALID), any());
    }

    @Test
    @DisplayName("Missing Run ID throws IllegalArgumentException")
    void missingRunIdThrowsException() {
        PaymentController.CreatePaymentRequest request = new PaymentController.CreatePaymentRequest(
                null, "some-key", 1000, "USD", "ref"
        );

        assertThrows(IllegalArgumentException.class, () -> controller.createPayment(request, null, null));
    }
}

