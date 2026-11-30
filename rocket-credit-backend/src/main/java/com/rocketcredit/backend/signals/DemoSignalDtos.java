package com.rocketcredit.backend.signals;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

/** Request and response bodies of the demo signal endpoints. */
public final class DemoSignalDtos {
    private DemoSignalDtos() {}
    /** Demo settings and the permission generation that invalidates older runs. */
    public record Settings(boolean locationEnabled, boolean socialEnabled, long permissionGeneration) {}
    /** Body of a settings change. */
    public record UpdateRequest(@NotNull Boolean locationEnabled, @NotNull Boolean socialEnabled) {}
    /** Body of a run request; sourceUrl is used only for a public page. */
    public record RunRequest(@jakarta.validation.constraints.NotBlank String scenarioId,
                             @jakarta.validation.constraints.Size(max = 300) String sourceUrl) {}
    /** Result of a run: job id, state and the report when finished. */
    public record RunAccepted(long jobId, String state, JsonNode report) {}
}
