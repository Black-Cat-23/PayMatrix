package io.github.sye1321.paylab.conformance;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.sye1321.paylab.provider.IdempotencyKey;
import io.github.sye1321.paylab.provider.JdbcProviderPaymentStore;
import io.github.sye1321.paylab.provider.MerchantReference;
import io.github.sye1321.paylab.provider.Money;
import io.github.sye1321.paylab.provider.Payment;
import io.github.sye1321.paylab.provider.PaymentId;
import io.github.sye1321.paylab.provider.PaymentIntent;
import io.github.sye1321.paylab.run.JdbcRunEventStore;
import io.github.sye1321.paylab.run.JdbcTestRunStore;
import io.github.sye1321.paylab.run.RunEvent;
import io.github.sye1321.paylab.run.RunEventType;
import io.github.sye1321.paylab.run.ScenarioId;
import io.github.sye1321.paylab.run.TestRun;
import io.github.sye1321.paylab.run.TestRunId;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

class ConcurrentDuplicateCreateConformanceEvaluatorTest {

    private final JdbcTestRunStore runs = Mockito.mock(JdbcTestRunStore.class);
    private final JdbcRunEventStore events = Mockito.mock(JdbcRunEventStore.class);
    private final JdbcProviderPaymentStore payments = Mockito.mock(JdbcProviderPaymentStore.class);

    private final ConcurrentDuplicateCreateConformanceEvaluator evaluator =
            new ConcurrentDuplicateCreateConformanceEvaluator(runs, events, payments);

    @Test
    void passesWhenBothRequestsResolveToSameSucceededPayment() {
        TestRunId runId = new TestRunId(UUID.randomUUID());
        TestRun run = new TestRun(runId, ScenarioId.CONCURRENT_DUPLICATE_CREATE, 1, Instant.now(), null, null, null);
        when(runs.require(runId)).thenReturn(run);

        PaymentId paymentId = new PaymentId("pay-100");
        Payment payment = new Payment(paymentId, new PaymentIntent(new Money(100, "USD"), new MerchantReference("ref-1")),
                new IdempotencyKey("key-1"));
        payment.startProcessing();
        payment.succeed();
        when(payments.findById(runId, paymentId)).thenReturn(Optional.of(payment));

        List<RunEvent> evidence = List.of(
                new RunEvent(1, runId, RunEventType.MERCHANT_REQUEST_OBSERVED, Instant.now(), "key-1", "fp-1", null, null, null, null, null),
                new RunEvent(2, runId, RunEventType.MERCHANT_REQUEST_OBSERVED, Instant.now(), "key-1", "fp-1", null, null, null, null, null),
                new RunEvent(3, runId, RunEventType.PAYMENT_REQUEST_RESOLVED, Instant.now(), "key-1", "fp-1", null, null, null, paymentId, null),
                new RunEvent(4, runId, RunEventType.PAYMENT_REQUEST_RESOLVED, Instant.now(), "key-1", "fp-1", null, null, null, paymentId, null),
                new RunEvent(5, runId, RunEventType.PAYMENT_COMMITTED, Instant.now(), null, null, null, null, null, paymentId, null)
        );
        when(events.findByRun(runId)).thenReturn(evidence);

        ConformanceEvaluation evaluation = evaluator.evaluate(runId);
        assertEquals(ConformanceVerdict.PASS, evaluation.verdict());
    }

    @Test
    void failsWhenRequestsResolveToDifferentPayments() {
        TestRunId runId = new TestRunId(UUID.randomUUID());
        TestRun run = new TestRun(runId, ScenarioId.CONCURRENT_DUPLICATE_CREATE, 1, Instant.now(), null, null, null);
        when(runs.require(runId)).thenReturn(run);

        List<RunEvent> evidence = List.of(
                new RunEvent(1, runId, RunEventType.MERCHANT_REQUEST_OBSERVED, Instant.now(), "key-1", "fp-1", null, null, null, null, null),
                new RunEvent(2, runId, RunEventType.MERCHANT_REQUEST_OBSERVED, Instant.now(), "key-1", "fp-1", null, null, null, null, null),
                new RunEvent(3, runId, RunEventType.PAYMENT_REQUEST_RESOLVED, Instant.now(), "key-1", "fp-1", null, null, null, new PaymentId("pay-1"), null),
                new RunEvent(4, runId, RunEventType.PAYMENT_REQUEST_RESOLVED, Instant.now(), "key-1", "fp-1", null, null, null, new PaymentId("pay-2"), null)
        );
        when(events.findByRun(runId)).thenReturn(evidence);

        ConformanceEvaluation evaluation = evaluator.evaluate(runId);
        assertEquals(ConformanceVerdict.FAIL, evaluation.verdict());
    }

    @Test
    void inconclusiveWhenOnlyOneRequestObserved() {
        TestRunId runId = new TestRunId(UUID.randomUUID());
        TestRun run = new TestRun(runId, ScenarioId.CONCURRENT_DUPLICATE_CREATE, 1, Instant.now(), null, null, null);
        when(runs.require(runId)).thenReturn(run);

        List<RunEvent> evidence = List.of(
                new RunEvent(1, runId, RunEventType.MERCHANT_REQUEST_OBSERVED, Instant.now(), "key-1", "fp-1", null, null, null, null, null),
                new RunEvent(2, runId, RunEventType.PAYMENT_REQUEST_RESOLVED, Instant.now(), "key-1", "fp-1", null, null, null, new PaymentId("pay-1"), null)
        );
        when(events.findByRun(runId)).thenReturn(evidence);

        ConformanceEvaluation evaluation = evaluator.evaluate(runId);
        assertEquals(ConformanceVerdict.INCONCLUSIVE, evaluation.verdict());
    }
}

