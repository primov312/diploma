package com.rocketcredit.backend.applications;

import com.rocketcredit.backend.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** REST endpoints for credit applications. */
@RestController
@RequestMapping("/api/applications")
public class ApplicationController {
    private final ApplicationService service;

    public ApplicationController(ApplicationService service) {
        this.service = service;
    }

    /** Submit an application; the Idempotency-Key header makes retries safe. */
    @PostMapping
    public ResponseEntity<ApplicationDtos.ApplicationDto> submit(@AuthenticationPrincipal AuthenticatedUser user,
                                                                 @Valid @RequestBody ApplicationDtos.SubmitRequest body,
                                                                 @RequestHeader("Idempotency-Key") String key) {
        var dto = service.submit(user.getId(), body, key);
        return ResponseEntity.created(URI.create("/api/applications/" + dto.id())).body(dto);
    }

    /** The customer's applications, newest first. */
    @GetMapping
    public List<ApplicationDtos.ApplicationDto> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return service.listForUser(user.getId());
    }

    /** One of the customer's applications, with its feature snapshot and consents. */
    @GetMapping("/{id}")
    public ApplicationDtos.ApplicationDto get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        return service.getForUser(user.getId(), id);
    }
}
