package io.github.sye1321.paylab;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {

    @Bean
    OpenAPI payLabOpenApi() {
        return new OpenAPI().info(new Info()
                .title("PayLab API")
                .version("V1")
                .description("Provider-neutral payment resilience lab for exercising payment integrations under "
                        + "ambiguous outcomes, idempotency failures, concurrency, and webhook delivery scenarios."));
    }
}
