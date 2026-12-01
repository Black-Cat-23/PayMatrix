package io.github.sye1321.paylab.run;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.github.sye1321.paylab.conformance.ConformanceEvaluation;
import io.github.sye1321.paylab.conformance.ConformanceService;
import io.github.sye1321.paylab.conformance.ConformanceVerdict;
import io.github.sye1321.paylab.conformance.JUnitXmlReportRenderer;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TestRunController.class)
class TestRunControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTestRunStore store;

    @MockitoBean
    private JdbcRunEventStore events;

    @MockitoBean
    private WebhookUrlValidator webhookUrls;

    @MockitoBean
    private ConformanceService conformance;

    @MockitoBean
    private JUnitXmlReportRenderer junitReports;

    @Test
    void createIdempotencyTestRunReturnsCreated() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.SAME_KEY_RETRY, 1, Instant.now(), null, null, null);
        when(store.create(eq(ScenarioId.SAME_KEY_RETRY), any(), any())).thenReturn(run);

        mockMvc.perform(post("/test-runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenario\":\"SAME_KEY_RETRY\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.runId").value(runId.toString()))
                .andExpect(jsonPath("$.scenario").value("SAME_KEY_RETRY"));
    }

    @Test
    void createWebhookTestRunValidatesWebhookUrl() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.ASYNC_SUCCESS, 1, Instant.now(), "http://localhost:8081/cb", null, null);
        when(webhookUrls.validate("http://localhost:8081/cb")).thenReturn("http://localhost:8081/cb");
        when(store.create(eq(ScenarioId.ASYNC_SUCCESS), eq("http://localhost:8081/cb"), any())).thenReturn(run);

        mockMvc.perform(post("/test-runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenario\":\"ASYNC_SUCCESS\",\"webhookUrl\":\"http://localhost:8081/cb\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.webhookUrl").value("http://localhost:8081/cb"));
    }

    @Test
    void getTestRunReturnsRunDetails() throws Exception {
        UUID runId = UUID.randomUUID();
        TestRun run = new TestRun(new TestRunId(runId), ScenarioId.SAME_KEY_RETRY, 1, Instant.now(), null, null, null);
        when(store.require(new TestRunId(runId))).thenReturn(run);

        mockMvc.perform(get("/test-runs/" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value(runId.toString()));
    }

    @Test
    void getConformanceReturnsEvaluation() throws Exception {
        UUID runId = UUID.randomUUID();
        ConformanceEvaluation evaluation = new ConformanceEvaluation(
                runId, ScenarioId.SAME_KEY_RETRY, 1, ConformanceVerdict.PASS, List.of()
        );
        when(conformance.evaluate(new TestRunId(runId))).thenReturn(evaluation);

        mockMvc.perform(get("/test-runs/" + runId + "/conformance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verdict").value("PASS"));
    }

    @Test
    void exportJunitXmlReturnsXml() throws Exception {
        UUID runId = UUID.randomUUID();
        ConformanceEvaluation evaluation = new ConformanceEvaluation(
                runId, ScenarioId.SAME_KEY_RETRY, 1, ConformanceVerdict.PASS, List.of()
        );
        when(conformance.requireFinalized(new TestRunId(runId))).thenReturn(evaluation);
        when(junitReports.render(evaluation)).thenReturn("<testsuite name=\"PayLab\" tests=\"1\"/>");

        mockMvc.perform(get("/test-runs/" + runId + "/report/junit.xml"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                .andExpect(content().string("<testsuite name=\"PayLab\" tests=\"1\"/>"));
    }
}

