package com.rocketcredit.backend.address;

import java.time.OffsetDateTime;
import java.util.List;

/** Response bodies of the housing endpoints. */
public final class HousingDtos {
    private HousingDtos() {}

    /** The last attempt to change the housing situation. */
    public record Attempt(long id, String claimedSituation, String status, List<String> checks, OffsetDateTime createdAt) {}

    /** {@code verified}: the current situation was set by a change whose document passed the checks. */
    public record Current(String housingSituation, int financialRevision, boolean verified, OffsetDateTime verifiedAt,
                          Attempt lastAttempt) {}

    /** Outcome of one housing change attempt. */
    public record Result(long id, String status, String claimedSituation, String housingSituation, int financialRevision,
                         String scenarioId, String dataSource, List<String> checks, OffsetDateTime createdAt) {}
}
