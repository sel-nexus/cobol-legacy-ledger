package com.moderndigitalbanking.history;

import com.moderndigitalbanking.auth.AuthResponse.UserResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Delegate history reads with the server-authenticated owner and raw validated filters. */
@RestController
@RequestMapping("/api/v1/history")
public class HistoryController {
    private final HistoryService service;
    /** Bind the ledger search service. */
    public HistoryController(HistoryService service) { this.service = service; }
    /** Search only the authenticated customer's persisted movement history. */
    @GetMapping
    public HistoryResponse search(@AuthenticationPrincipal UserResponse user,
            @RequestParam(required=false) String accountId, @RequestParam(required=false) String q,
            @RequestParam(required=false) String type, @RequestParam(required=false) String from,
            @RequestParam(required=false) String to, @RequestParam(required=false) String page,
            @RequestParam(required=false) String size) {
        return service.search(user.id(), accountId, q, type, from, to, page, size);
    }
}
