package com.rocketcredit.backend.address;

import com.fasterxml.jackson.databind.JsonNode;
import com.rocketcredit.backend.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** REST endpoints for postal-code lookup and monthly living-cost assumptions. */
@RestController
public class MonthlyLivingCostController {
    private final MonthlyLivingCostService service;
    private final MonthlyCostResolver costs;

    public MonthlyLivingCostController(MonthlyLivingCostService service, MonthlyCostResolver costs) {
        this.service = service; this.costs = costs;
    }

    /** Resolve a postal code to its Budapest district. */
    @GetMapping("/api/address/postal-code")
    public JsonNode postal(@RequestParam String postalCode) { return costs.postalCode(postalCode); }

    /** The customer's current monthly cost estimate. */
    @GetMapping("/api/me/monthly-living-costs")
    public JsonNode current(@AuthenticationPrincipal AuthenticatedUser user) { return service.current(user.getId()); }

    /** Preview an estimate for unsaved assumptions; nothing is stored. */
    @PostMapping("/api/me/monthly-living-costs/preview")
    public JsonNode preview(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody JsonNode request) {
        return service.preview(user.getId(), request);
    }

    /** Save new assumptions and queue a recalculation. */
    @PutMapping("/api/me/monthly-living-costs")
    public JsonNode save(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody JsonNode request) {
        return service.save(user.getId(), request);
    }
}
