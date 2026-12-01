package io.github.sye1321.paylab.provider;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import io.github.sye1321.paylab.run.JdbcRunEventStore;
import io.github.sye1321.paylab.run.JdbcTestRunStore;
import io.github.sye1321.paylab.run.ScenarioId;
import io.github.sye1321.paylab.run.TestRun;
import io.github.sye1321.paylab.run.TestRunId;
import io.github.sye1321.paylab.webhook.JdbcWebhookStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentController.class)
class PaymentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcProviderPaymentStore paymentStore;

    @MockitoBean
    private JdbcTestRunStore testRunStore;

    @MockitoBean
    private JdbcRunEventStore runEvents;

    @MockitoBean
    private JdbcWebhookStore webhookStore;

    @Test
    void createPaymentReturnsCreated() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.SAME_KEY_RETRY, 1, Instant.now(), null, null, null);
        when(testRunStore.requireOpen(new TestRunId(runId))).thenReturn(run);

        PaymentId paymentId = new PaymentId("pay-uuid-1");
        PaymentIntent intent = new PaymentIntent(new Money(1000, "USD"), new MerchantReference("order-101"));
        IdempotencyKey key = new IdempotencyKey("idem-key-1");
        Payment payment = new Payment(paymentId, intent, key);

        when(paymentStore.createOrResolve(eq(new TestRunId(runId)), eq(key), any(PaymentIntent.class)))
                .thenReturn(new PaymentCreationResult(payment, true));
        when(paymentStore.markSucceeded(paymentId)).thenReturn(payment);

        mockMvc.perform(post("/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "runId": "%s",
                                  "idempotencyKey": "idem-key-1",
                                  "amountMinor": 1000,
                                  "currency": "USD",
                                  "merchantReference": "order-101"
                                }
                                """.formatted(runId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentId").value("pay-uuid-1"))
                .andExpect(jsonPath("$.idempotencyKey").value("idem-key-1"))
                .andExpect(jsonPath("$.amountMinor").value(1000))
                .andExpect(jsonPath("$.currency").value("USD"));
    }

    @Test
    void getPaymentReturnsPayment() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.SAME_KEY_RETRY, 1, Instant.now(), null, null, null);
        when(testRunStore.require(new TestRunId(runId))).thenReturn(run);

        PaymentId paymentId = new PaymentId("pay-uuid-1");
        PaymentIntent intent = new PaymentIntent(new Money(1000, "USD"), new MerchantReference("order-101"));
        IdempotencyKey key = new IdempotencyKey("idem-key-1");
        Payment payment = new Payment(paymentId, intent, key);

        when(paymentStore.findById(new TestRunId(runId), paymentId)).thenReturn(Optional.of(payment));

        mockMvc.perform(get("/payments/pay-uuid-1?runId=" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value("pay-uuid-1"))
                .andExpect(jsonPath("$.amountMinor").value(1000));
    }

    @Test
    void createPaymentWithConflictingKeyReturnsConflict() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.KEY_REUSE_DIFFERENT_PAYLOAD, 1, Instant.now(), null, null, null);
        when(testRunStore.requireOpen(new TestRunId(runId))).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("reuse-key");
        when(paymentStore.createOrResolve(eq(new TestRunId(runId)), eq(key), any(PaymentIntent.class)))
                .thenThrow(new IdempotencyConflictException(key));

        mockMvc.perform(post("/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "runId": "%s",
                                  "idempotencyKey": "reuse-key",
                                  "amountMinor": 2000,
                                  "currency": "USD",
                                  "merchantReference": "order-102"
                                }
                                """.formatted(runId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void concurrentDuplicateCreateReplaySkipsRendezvousWhenAlreadyExists() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.CONCURRENT_DUPLICATE_CREATE, 1, Instant.now(), null, null, null);
        when(testRunStore.requireOpen(new TestRunId(runId))).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("race-key");
        when(paymentStore.existsByRunAndIdempotencyKey(new TestRunId(runId), key)).thenReturn(true);

        PaymentId paymentId = new PaymentId("pay-existing");
        PaymentIntent intent = new PaymentIntent(new Money(500, "USD"), new MerchantReference("order-race"));
        Payment payment = new Payment(paymentId, intent, key);

        when(paymentStore.createOrResolve(eq(new TestRunId(runId)), eq(key), any(PaymentIntent.class)))
                .thenReturn(new PaymentCreationResult(payment, false));

        mockMvc.perform(post("/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "runId": "%s",
                                  "idempotencyKey": "race-key",
                                  "amountMinor": 500,
                                  "currency": "USD",
                                  "merchantReference": "order-race"
                                }
                                """.formatted(runId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value("pay-existing"));
    }

    @Test
    void preCommitTimeoutScenarioInjectsFailureAndReturns503() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.TIMEOUT_BEFORE_COMMIT, 1, Instant.now(), null, 10, null);
        when(testRunStore.requireOpen(new TestRunId(runId))).thenReturn(run);

        IdempotencyKey key = new IdempotencyKey("timeout-key");
        when(runEvents.tryAppendPreCommitTimeoutInjected(eq(new TestRunId(runId)), eq(key), any(), eq(10)))
                .thenReturn(true);

        mockMvc.perform(post("/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "runId": "%s",
                                  "idempotencyKey": "timeout-key",
                                  "amountMinor": 1000,
                                  "currency": "USD",
                                  "merchantReference": "order-timeout"
                                }
                                """.formatted(runId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PRE_COMMIT_FAILURE"));
    }
}

