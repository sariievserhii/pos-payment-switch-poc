package dev.sariiev.posswitch.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger UI at {@code /swagger-ui.html}, OpenAPI spec at {@code /v3/api-docs}. */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI posSwitchOpenApi() {
        return new OpenAPI().info(new Info()
                .title("POS Payment Switch PoC")
                .version("v1")
                .description("""
                        Terminal-facing REST API of a card-present payment switch. Sales are forwarded to the \
                        issuer as ISO 8583 over TCP.

                        Test cards (simulated issuer):
                        - `4761739001010010` approved `00`
                        - `4761739001010002` declined `05`
                        - `4761739001040009` bank answers after the 1 s timeout → `REVERSAL_PENDING` (91), then `REVERSED`
                        - any card, amount > 1000.00 → declined `51`

                        Retrying the same terminal + STAN returns the stored result (`duplicate: true`); \
                        the same STAN with a different amount → 409."""));
    }
}
