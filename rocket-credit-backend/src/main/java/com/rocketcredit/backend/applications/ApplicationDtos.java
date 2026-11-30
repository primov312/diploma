// AI-assisted (Claude), 2026: human review fields added; reviewed by the author.
package com.rocketcredit.backend.applications;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** Request and response bodies of the application endpoints. */
public final class ApplicationDtos {
    private ApplicationDtos() {}

    /**
     * One request shape for both entry points. Direct: partnerSlug + requestedAmount.
     * From a store page: partnerSlug + productId (the price is resolved server-side; a
     * requestedAmount, if also sent, must match it).
     */
    public record SubmitRequest(
            @NotBlank String partnerSlug,
            @Positive @Digits(integer = 10, fraction = 2) BigDecimal requestedAmount,
            Long productId,
            boolean useAi,
            Long quoteId
    ) {}

    /** An application with its decision, explanation, repayment quote and review state. */
    public record ApplicationDto(
            Long id,
            String partnerSlug,
            String partnerName,
            Long productId,
            String productName,
            BigDecimal requestedAmount,
            String currency,
            String decisionStatus,
            BigDecimal score,
            BigDecimal possibleAmount,
            List<String> reasons,
            Map<String, Object> factors,
            boolean aiRequested,
            String aiStatus,
            String policyVersion,
            String modelVersion,
            String preparationMode,
            OffsetDateTime observedAt,
            OffsetDateTime createdAt,
            /** present on the detail view only */
            Map<String, Object> featureSnapshot,
            com.rocketcredit.backend.payments.CreditQuotes.Quote quote,
            Long loanId, boolean canAccept, String acceptanceUnavailableReason,
            /** consents in force when the decision was made; detail view only, null for older applications */
            Map<String, Object> consent,
            /**
             * Human intervention on a REVIEW decision: OPEN until an administrator decides, then APPROVED or
             * REJECTED; null for automated APPROVED/REJECTED decisions. The automated fields above never change.
             */
            String reviewState,
            String reviewNote,
            /** the amount the administrator approved; the loan uses it when the customer accepts */
            BigDecimal reviewApprovedAmount
    ) {}
}
