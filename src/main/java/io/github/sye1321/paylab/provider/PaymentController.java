package io.github.sye1321.paylab.provider;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import io.github.sye1321.paylab.run.JdbcRunEventStore;
import io.github.sye1321.paylab.run.JdbcTestRunStore;
import io.github.sye1321.paylab.run.TestRun;
import io.github.sye1321.paylab.run.TestRunId;
import io.github.sye1321.paylab.webhook.JdbcWebhookStore;
import io.github.sye1321.paylab.webhook.SignatureMode;
import io.github.sye1321.paylab.webhook.WebhookEvent;
import io.github.sye1321.paylab.webhook.WebhookEventType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payments")
@Tag(name = "Payments", description = "Provider payment operations and scenario fault injection")
public class PaymentController {

    private final JdbcProviderPaymentStore paymentStore;
    private final JdbcTestRunStore testRunStore;
    private final JdbcRunEventStore runEvents;
    private final JdbcWebhookStore webhookStore;

    // Rendezvous barrier for CONCURRENT_DUPLICATE_CREATE scenario
    private final ConcurrentHashMap<String, CompletableFuture<Void>> rendezvousMap = new ConcurrentHashMap<>();

    public PaymentController(JdbcProviderPaymentStore paymentStore, JdbcTestRunStore testRunStore,
                             JdbcRunEventStore runEvents, JdbcWebhookStore webhookStore) {
        this.paymentStore = paymentStore;
        this.testRunStore = testRunStore;
        this.runEvents = runEvents;
        this.webhookStore = webhookStore;
    }

    @PostMapping
    @Operation(summary = "Create or resolve a payment", description = """
            Creates a logical payment under the specified test run, or idempotently resolves an existing payment.
            Applies scenario-specific fault injection (delays, pre-commit failure, webhooks, or concurrency rendezvous).
            """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Payment created or idempotently resolved",
                    content = @Content(schema = @Schema(implementation = PaymentResponse.class))),
            @ApiResponse(responseCode = "201", description = "Payment created",
                    content = @Content(schema = @Schema(implementation = PaymentResponse.class))),
            @ApiResponse(responseCode = "400", description = "INVALID_PAYMENT_REQUEST",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "TEST_RUN_NOT_FOUND",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "409", description = "IDEMPOTENCY_CONFLICT or TEST_RUN_FINALIZED",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "503", description = "PRE_COMMIT_FAILURE",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class)))
    })
    public ResponseEntity<?> createPayment(
            @Valid @RequestBody CreatePaymentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
            @RequestHeader(value = "PayLab-Run-Id", required = false) UUID headerRunId) {

        UUID effectiveRunId = request.runId() != null ? request.runId() : headerRunId;
        if (effectiveRunId == null) {
            throw new IllegalArgumentException("Run ID must be specified in request body or PayLab-Run-Id header");
        }

        String effectiveKey = request.idempotencyKey() != null ? request.idempotencyKey() : headerKey;
        if (effectiveKey == null || effectiveKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency key must not be blank");
        }

        TestRunId runId = new TestRunId(effectiveRunId);
        TestRun run = testRunStore.requireOpen(runId);

        IdempotencyKey idempotencyKey = new IdempotencyKey(effectiveKey);
        Money money = new Money(request.amountMinor(), request.currency());
        MerchantReference merchantReference = new MerchantReference(request.merchantReference());
        PaymentIntent intent = new PaymentIntent(money, merchantReference);
        String fingerprint = intent.fingerprint();

        // 1. Record MERCHANT_REQUEST_OBSERVED
        runEvents.appendMerchantRequestObserved(runId, idempotencyKey, fingerprint);

        // 2. Scenario-specific pre-commit behaviors
        switch (run.scenario()) {
            case TIMEOUT_BEFORE_COMMIT -> {
                int delay = run.responseDelayMillis() != null ? run.responseDelayMillis() : 2000;
                boolean injected = runEvents.tryAppendPreCommitTimeoutInjected(runId, idempotencyKey, fingerprint, delay);
                if (injected) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                            .body(new PaymentHttpErrors.ApiError("PRE_COMMIT_FAILURE", "Transport failure before provider execution"));
                }
            }
            case CONCURRENT_DUPLICATE_CREATE -> {
                // If the payment already exists in the provider store, this is a later replay:
                // do not wait for another race participant.
                if (!paymentStore.existsByRunAndIdempotencyKey(runId, idempotencyKey)) {
                    String rendezvousKey = runId.value() + ":" + idempotencyKey.value();
                    CompletableFuture<Void> secondArrived = rendezvousMap.putIfAbsent(rendezvousKey, new CompletableFuture<>());
                    if (secondArrived == null) {
                        // First thread: wait briefly for the second thread to arrive
                        CompletableFuture<Void> myFuture = rendezvousMap.get(rendezvousKey);
                        try {
                            if (myFuture != null) {
                                myFuture.get(3, TimeUnit.SECONDS);
                            }
                        } catch (Exception ignored) {
                        } finally {
                            rendezvousMap.remove(rendezvousKey);
                        }
                    } else {
                        // Second thread: release the first thread, both enter createOrResolve concurrently!
                        secondArrived.complete(null);
                        rendezvousMap.remove(rendezvousKey);
                    }
                }
            }
            default -> {
            }
        }

        // 3. Authority operation: atomic create-or-resolve in PostgreSQL
        PaymentCreationResult result = paymentStore.createOrResolve(runId, idempotencyKey, intent);
        Payment payment = result.payment();

        // Record resolution evidence
        runEvents.appendPaymentRequestResolved(runId, idempotencyKey, fingerprint, payment.id());

        // If newly created, transition CREATED -> PROCESSING -> SUCCEEDED and commit evidence
        if (result.created()) {
            paymentStore.startProcessing(payment.id());
            payment = paymentStore.markSucceeded(payment.id());
            runEvents.appendPaymentCommitted(runId, payment.id());

            // Schedule webhooks based on scenario configuration
            scheduleWebhooksForScenario(run, payment);

            // Handle TIMEOUT_AFTER_COMMIT delay
            if (run.scenario() == io.github.sye1321.paylab.run.ScenarioId.TIMEOUT_AFTER_COMMIT) {
                int delay = run.responseDelayMillis() != null ? run.responseDelayMillis() : 2000;
                runEvents.appendResponseDelayInjected(runId, payment.id(), delay);
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(payment, runId));
        }

        // Idempotently resolved existing payment
        return ResponseEntity.ok(PaymentResponse.from(payment, runId));
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Lookup a payment", description = "Retrieves authoritative provider payment by ID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Payment found",
                    content = @Content(schema = @Schema(implementation = PaymentResponse.class))),
            @ApiResponse(responseCode = "404", description = "PAYMENT_NOT_FOUND or TEST_RUN_NOT_FOUND",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class)))
    })
    public PaymentResponse getPayment(
            @PathVariable String paymentId,
            @RequestParam(required = false) UUID runId,
            @RequestHeader(value = "PayLab-Run-Id", required = false) UUID headerRunId) {

        UUID effectiveRunId = runId != null ? runId : headerRunId;
        if (effectiveRunId == null) {
            throw new IllegalArgumentException("Run ID must be provided via query param 'runId' or PayLab-Run-Id header");
        }

        TestRunId trId = new TestRunId(effectiveRunId);
        testRunStore.require(trId);

        Payment payment = paymentStore.findById(trId, new PaymentId(paymentId))
                .orElseThrow(() -> new PaymentNotFoundException(new PaymentId(paymentId)));

        runEvents.appendMerchantStatusQueryObserved(trId, payment.id());
        return PaymentResponse.from(payment, trId);
    }

    private void scheduleWebhooksForScenario(TestRun run, Payment payment) {
        if (run.webhookUrl() == null || run.webhookUrl().isBlank()) {
            return;
        }

        Instant now = Instant.now();
        switch (run.scenario()) {
            case ASYNC_SUCCESS -> {
                UUID eventId = UUID.randomUUID();
                byte[] payload = buildWebhookPayload(eventId, WebhookEventType.PAYMENT_SUCCEEDED, payment, run.runId());
                WebhookEvent event = new WebhookEvent(eventId, run.runId(), payment.id(),
                        WebhookEventType.PAYMENT_SUCCEEDED, payload, now);
                if (webhookStore.insertEventAndDelivery(event, 1, 0, SignatureMode.VALID, now)) {
                    runEvents.appendWebhookScheduled(run.runId(), eventId);
                }
            }
            case DUPLICATE_WEBHOOK -> {
                UUID eventId = UUID.randomUUID();
                byte[] payload = buildWebhookPayload(eventId, WebhookEventType.PAYMENT_SUCCEEDED, payment, run.runId());
                WebhookEvent event = new WebhookEvent(eventId, run.runId(), payment.id(),
                        WebhookEventType.PAYMENT_SUCCEEDED, payload, now);
                if (webhookStore.insertEventAndDelivery(event, 2, 0, SignatureMode.VALID, now)) {
                    runEvents.appendWebhookScheduled(run.runId(), eventId);
                }
            }
            case OUT_OF_ORDER_WEBHOOK -> {
                // Schedule SUCCEEDED first, PROCESSING second with small delay
                UUID succeededEventId = UUID.randomUUID();
                byte[] succeededPayload = buildWebhookPayload(succeededEventId, WebhookEventType.PAYMENT_SUCCEEDED, payment, run.runId());
                WebhookEvent succeededEvent = new WebhookEvent(succeededEventId, run.runId(), payment.id(),
                        WebhookEventType.PAYMENT_SUCCEEDED, succeededPayload, now);

                UUID processingEventId = UUID.randomUUID();
                byte[] processingPayload = buildWebhookPayload(processingEventId, WebhookEventType.PAYMENT_PROCESSING, payment, run.runId());
                WebhookEvent processingEvent = new WebhookEvent(processingEventId, run.runId(), payment.id(),
                        WebhookEventType.PAYMENT_PROCESSING, processingPayload, now.minusSeconds(1));

                if (webhookStore.insertEventAndDelivery(succeededEvent, 1, 0, SignatureMode.VALID, now)) {
                    runEvents.appendWebhookScheduled(run.runId(), succeededEventId);
                }
                if (webhookStore.insertEventAndDelivery(processingEvent, 1, 0, SignatureMode.VALID, now.plusMillis(50))) {
                    runEvents.appendWebhookScheduled(run.runId(), processingEventId);
                }
            }
            case WEBHOOK_RETRY -> {
                UUID eventId = UUID.randomUUID();
                byte[] payload = buildWebhookPayload(eventId, WebhookEventType.PAYMENT_SUCCEEDED, payment, run.runId());
                WebhookEvent event = new WebhookEvent(eventId, run.runId(), payment.id(),
                        WebhookEventType.PAYMENT_SUCCEEDED, payload, now);
                if (webhookStore.insertEventAndDelivery(event, 1, 1, SignatureMode.VALID, now)) {
                    runEvents.appendWebhookScheduled(run.runId(), eventId);
                }
            }
            case INVALID_SIGNATURE -> {
                UUID eventId = UUID.randomUUID();
                byte[] payload = buildWebhookPayload(eventId, WebhookEventType.PAYMENT_SUCCEEDED, payment, run.runId());
                WebhookEvent event = new WebhookEvent(eventId, run.runId(), payment.id(),
                        WebhookEventType.PAYMENT_SUCCEEDED, payload, now);
                if (webhookStore.insertEventAndDelivery(event, 1, 0, SignatureMode.INVALID, now)) {
                    runEvents.appendWebhookScheduled(run.runId(), eventId);
                }
            }
            default -> {
            }
        }
    }

    private byte[] buildWebhookPayload(UUID eventId, WebhookEventType eventType, Payment payment, TestRunId runId) {
        String json = """
                {
                  "eventId": "%s",
                  "eventType": "%s",
                  "runId": "%s",
                  "paymentId": "%s",
                  "amountMinor": %d,
                  "currency": "%s",
                  "merchantReference": "%s",
                  "status": "%s",
                  "occurredAt": "%s"
                }
                """.formatted(
                eventId,
                eventType.name(),
                runId.value(),
                payment.id().value(),
                payment.intent().amount().minorUnits(),
                payment.intent().amount().currency(),
                payment.intent().merchantReference().value(),
                payment.status().name(),
                Instant.now().toString());
        return json.getBytes(StandardCharsets.UTF_8);
    }

    public record CreatePaymentRequest(
            UUID runId,
            String idempotencyKey,
            @Positive long amountMinor,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
            @NotBlank String merchantReference) {
    }

    public record PaymentResponse(
            String paymentId,
            UUID runId,
            String idempotencyKey,
            PaymentStatus status,
            long amountMinor,
            String currency,
            String merchantReference) {

        static PaymentResponse from(Payment payment, TestRunId runId) {
            return new PaymentResponse(
                    payment.id().value(),
                    runId.value(),
                    payment.idempotencyKey().value(),
                    payment.status(),
                    payment.intent().amount().minorUnits(),
                    payment.intent().amount().currency(),
                    payment.intent().merchantReference().value()
            );
        }
    }
}

