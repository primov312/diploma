package com.rocketcredit.backend.affordability;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** Response bodies of the affordability endpoints. */
public final class AffordabilityDtos {
    private AffordabilityDtos() {}

    /** The possible amount at one partner, limited by its cap. */
    public record PartnerAmount(String slug, BigDecimal cap, BigDecimal possibleAmount) {}
    /** The latest estimate, with its breakdown and per-partner amounts. */
    public record Estimate(String status, OffsetDateTime calculatedAt, long generation, int financialRevision,
                           String formulaVersion, String policyVersion, String currency, int termMonths,
                           BigDecimal baseAmount, BigDecimal monthlyPaymentCapacity,
                           Map<String, BigDecimal> breakdown, List<PartnerAmount> partners,
                           List<String> reasons, boolean stale, com.fasterxml.jackson.databind.JsonNode localCostContext) {}
    /** The estimate for one month of the history chart. */
    public record HistoryPoint(YearMonth month, OffsetDateTime calculatedAt, BigDecimal amount,
                               Map<String, BigDecimal> partnerAmounts, String formulaVersion,
                               String policyVersion, String dataSource) {}
    /** One background calculation job. */
    public record Job(long id, String state, int attemptCount, String failureCode,
                      OffsetDateTime createdAt, OffsetDateTime completedAt) {}
}
