package com.moderndigitalbanking.shared;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Expose a public non-sensitive liveness probe. */
@RestController
public class HealthController {
    /** Confirm the API process is serving requests. */
    @GetMapping("/api/health")
    public Map<String, String> health() { return Map.of("status", "UP"); }
}
