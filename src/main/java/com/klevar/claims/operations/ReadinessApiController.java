package com.klevar.claims.operations;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReadinessApiController {

    private final ReadinessService readinessService;

    public ReadinessApiController(ReadinessService readinessService) {
        if (readinessService == null) {
            throw new IllegalArgumentException("readinessService is required");
        }
        this.readinessService = readinessService;
    }

    @GetMapping("/api/ready")
    public ResponseEntity<ReadinessService.ReadinessResponse> ready() {
        ReadinessService.ReadinessResponse response = readinessService.check();
        HttpStatus status = "UP".equals(response.status()) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(response);
    }
}
