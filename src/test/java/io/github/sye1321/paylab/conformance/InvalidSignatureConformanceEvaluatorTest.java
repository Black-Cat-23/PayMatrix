package io.github.sye1321.paylab.conformance;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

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

class InvalidSignatureConformanceEvaluatorTest {

    private final JdbcTestRunStore runs = Mockito.mock(JdbcTestRunStore.class);
    private final JdbcRunEventStore events = Mockito.mock(JdbcRunEventStore.class);

    private final InvalidSignatureConformanceEvaluator evaluator =
            new InvalidSignatureConformanceEvaluator(runs, events);

    @Test
    void passesWhenMerchantRejectsInvalidSignatureWith4xx() {
        TestRunId runId = new TestRunId(UUID.randomUUID());
        TestRun run = new TestRun(runId, ScenarioId.INVALID_SIGNATURE, 1, Instant.now(), "http://localhost/cb", null, null);
        when(runs.require(runId)).thenReturn(run);

        UUID webhookEventId = UUID.randomUUID();
        List<RunEvent> evidence = List.of(
                new RunEvent(1, runId, RunEventType.WEBHOOK_SCHEDULED, Instant.now(), null, null, webhookEventId, null, null, null, null),
                new RunEvent(2, runId, RunEventType.WEBHOOK_RESPONSE_OBSERVED, Instant.now(), null, null, webhookEventId, 401, "NON_2XX", null, null)
        );
        when(events.findByRun(runId)).thenReturn(evidence);

        ConformanceEvaluation evaluation = evaluator.evaluate(runId);
        assertEquals(ConformanceVerdict.PASS, evaluation.verdict());
    }

    @Test
    void failsWhenMerchantAcknowledgesInvalidSignatureWith2xx() {
        TestRunId runId = new TestRunId(UUID.randomUUID());
        TestRun run = new TestRun(runId, ScenarioId.INVALID_SIGNATURE, 1, Instant.now(), "http://localhost/cb", null, null);
        when(runs.require(runId)).thenReturn(run);

        UUID webhookEventId = UUID.randomUUID();
        List<RunEvent> evidence = List.of(
                new RunEvent(1, runId, RunEventType.WEBHOOK_SCHEDULED, Instant.now(), null, null, webhookEventId, null, null, null, null),
                new RunEvent(2, runId, RunEventType.WEBHOOK_RESPONSE_OBSERVED, Instant.now(), null, null, webhookEventId, 200, "ACKNOWLEDGED", null, null)
        );
        when(events.findByRun(runId)).thenReturn(evidence);

        ConformanceEvaluation evaluation = evaluator.evaluate(runId);
        assertEquals(ConformanceVerdict.FAIL, evaluation.verdict());
    }

    @Test
    void inconclusiveWhenNoResponseObservedYet() {
        TestRunId runId = new TestRunId(UUID.randomUUID());
        TestRun run = new TestRun(runId, ScenarioId.INVALID_SIGNATURE, 1, Instant.now(), "http://localhost/cb", null, null);
        when(runs.require(runId)).thenReturn(run);

        UUID webhookEventId = UUID.randomUUID();
        List<RunEvent> evidence = List.of(
                new RunEvent(1, runId, RunEventType.WEBHOOK_SCHEDULED, Instant.now(), null, null, webhookEventId, null, null, null, null)
        );
        when(events.findByRun(runId)).thenReturn(evidence);

        ConformanceEvaluation evaluation = evaluator.evaluate(runId);
        assertEquals(ConformanceVerdict.INCONCLUSIVE, evaluation.verdict());
    }
}

