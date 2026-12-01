package io.github.sye1321.paylab.conformance;

import java.util.List;
import java.util.UUID;

import io.github.sye1321.paylab.run.ScenarioId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JUnitXmlReportRendererTest {

    @Test
    void rendersPassFailAndInconclusiveReport() {
        JUnitXmlReportRenderer renderer = new JUnitXmlReportRenderer();

        AssertionEvaluation assertion1 = new AssertionEvaluation(
                "AMBIGUOUS_OUTCOME_RECOVERY", "INV-01", ConformanceVerdict.PASS,
                "Safe replay observed", List.of(1L, 2L));

        AssertionEvaluation assertion2 = new AssertionEvaluation(
                "IDEMPOTENT_REPLAY", "INV-02", ConformanceVerdict.FAIL,
                "New key used for retry", List.of(3L, 4L));

        AssertionEvaluation assertion3 = new AssertionEvaluation(
                "IDEMPOTENCY_KEY_SCOPE", "INV-03", ConformanceVerdict.INCONCLUSIVE,
                "Incomplete evidence", List.of(5L));

        ConformanceEvaluation evaluation = new ConformanceEvaluation(
                UUID.randomUUID(), ScenarioId.SAME_KEY_RETRY, 1, ConformanceVerdict.FAIL,
                List.of(assertion1, assertion2, assertion3));

        String xml = renderer.render(evaluation);

        assertTrue(xml.startsWith("<?xml"));
        assertTrue(xml.contains("<testsuite"));
        assertTrue(xml.contains("tests=\"3\""));
        assertTrue(xml.contains("failures=\"1\""));
        assertTrue(xml.contains("skipped=\"1\""));
        assertTrue(xml.contains("<failure message=\"New key used for retry\">"));
        assertTrue(xml.contains("<skipped message=\"Incomplete evidence\""));
    }
}

