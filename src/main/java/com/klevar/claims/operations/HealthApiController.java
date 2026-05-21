package com.klevar.claims.operations;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@RestController
public class HealthApiController {

    private static final String APPLICATION_NAME = "returns-claims-orchestration-engine";

    private final ClaimsRuntimeProperties properties;
    private final Clock clock;

    public HealthApiController(ClaimsRuntimeProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @GetMapping("/api/health")
    public HealthResponse health() {
        return new HealthResponse("UP", APPLICATION_NAME, properties.environment(), Instant.now(clock),
                Map.of("application", "UP"));
    }

    public record HealthResponse(String status, String application, String environment, Instant timestamp,
            Map<String, String> checks) {
    }
}
