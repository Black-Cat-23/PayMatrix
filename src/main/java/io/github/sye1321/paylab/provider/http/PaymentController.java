package io.github.sye1321.paylab.provider.http;

import java.util.UUID;

import io.github.sye1321.paylab.provider.IdempotencyKey;
import io.github.sye1321.paylab.provider.MerchantReference;
import io.github.sye1321.paylab.provider.Money;
import io.github.sye1321.paylab.provider.PaymentId;
import io.github.sye1321.paylab.provider.PaymentIntent;
import io.github.sye1321.paylab.provider.PaymentNotFoundException;
import io.github.sye1321.paylab.run.PaymentRequestOrchestrator;
import io.github.sye1321.paylab.run.PaymentRequestResult;
import io.github.sye1321.paylab.run.ResponseDelayApplier;
import io.github.sye1321.paylab.run.TestRunId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payments")
@Tag(name = "Payments", description = "Payment creation, replay, and provider-state queries")
public class PaymentController {

    private final PaymentRequestOrchestrator requests;
    private final ResponseDelayApplier responseDelays;

    public PaymentController(PaymentRequestOrchestrator requests, ResponseDelayApplier responseDelays) {
        this.requests = requests;
        this.responseDelays = responseDelays;
    }

    @PostMapping
    @Operation(summary = "Create or replay a payment",
            description = "Creates or replays a payment within an active PayLab test run. The idempotency key is "
                    + "scoped to the run and identifies the provider operation for replay and conflict semantics.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Payment created or replayed",
                    content = @Content(schema = @Schema(implementation = PaymentResponse.class))),
            @ApiResponse(responseCode = "400", description = "INVALID_REQUEST",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "TEST_RUN_NOT_FOUND",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "409", description = "IDEMPOTENCY_CONFLICT or TEST_RUN_FINALIZED",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "503", description = "PRE_COMMIT_FAILURE or CONCURRENT_CREATE_UNAVAILABLE",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class)))
    })
    public PaymentResponse create(
            @Parameter(description = "Active PayLab test run", required = true,
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestHeader("PayLab-Run-Id") UUID runId,
            @Parameter(description = "Provider operation key for replay and conflict semantics", required = true,
                    schema = @Schema(type = "string", minLength = 1))
            @RequestHeader("Idempotency-Key") @NotBlank String key,
            @Valid @RequestBody CreatePaymentRequest request) {
        PaymentIntent intent = new PaymentIntent(
                new Money(request.amountMinor(), request.currency()),
                new MerchantReference(request.merchantReference()));
        TestRunId testRunId = new TestRunId(runId);
        PaymentRequestResult result = requests.create(testRunId, new IdempotencyKey(key), intent);
        responseDelays.apply(testRunId, result.payment().id(), result.responseDelayMillis());
        return PaymentResponse.from(result.payment());
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Query payment state",
            description = "Retrieves provider payment state within an active PayLab test run.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Payment state",
                    content = @Content(schema = @Schema(implementation = PaymentResponse.class))),
            @ApiResponse(responseCode = "400", description = "INVALID_REQUEST",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "404", description = "PAYMENT_NOT_FOUND or TEST_RUN_NOT_FOUND",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class))),
            @ApiResponse(responseCode = "409", description = "TEST_RUN_FINALIZED",
                    content = @Content(schema = @Schema(implementation = PaymentHttpErrors.ApiError.class)))
    })
    public PaymentResponse get(
            @Parameter(description = "Active PayLab test run", required = true,
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestHeader("PayLab-Run-Id") UUID runId,
            @PathVariable String paymentId) {
        PaymentId id = new PaymentId(paymentId);
        return PaymentResponse.from(requests.findById(new TestRunId(runId), id)
                .orElseThrow(() -> new PaymentNotFoundException(id)));
    }
}
