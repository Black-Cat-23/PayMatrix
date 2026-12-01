package io.github.sye1321.paylab.provider.http;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record CreatePaymentRequest(
        @Schema(description = "Payment amount in minor currency units", example = "10000")
        @NotNull @Positive Long amountMinor,
        @Schema(description = "Three-letter uppercase currency code", example = "ETB")
        @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
        @Schema(description = "Merchant-defined payment reference", example = "order-123")
        @NotBlank String merchantReference) {
}
