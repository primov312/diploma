package com.rocketcredit.backend.analysis;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * What the backend sends to Python: derived features only. No user ID, name,
 * email or session data. A null section means "evidence missing" and makes the
 * analysis return REVIEW.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FeatureBundle(
        BigDecimal requestedAmount,
        String currency,
        BigDecimal partnerCap,
        boolean useAi,
        OffsetDateTime observedAt,
        Profile profile,
        History history,
        Finance finance,
        AffordabilityRequest.Inputs affordability,
        com.rocketcredit.backend.payments.RepaymentCalculator.Terms repaymentTerms
) {
    /** Convenience constructors for callers that do not send every section. */
    public FeatureBundle(BigDecimal requestedAmount, String currency, BigDecimal partnerCap, boolean useAi,
                        OffsetDateTime observedAt, Profile profile, History history, Finance finance) {
        this(requestedAmount, currency, partnerCap, useAi, observedAt, profile, history, finance, null, null);
    }
    public FeatureBundle(BigDecimal amount,String currency,BigDecimal cap,boolean ai,OffsetDateTime at,Profile profile,History history,Finance finance,AffordabilityRequest.Inputs affordability) {
        this(amount,currency,cap,ai,at,profile,history,finance,affordability,null);
    }
    /** Copy of this bundle with repayment terms attached. */
    public FeatureBundle withTerms(com.rocketcredit.backend.payments.RepaymentCalculator.Terms terms) {
        return new FeatureBundle(requestedAmount,currency,partnerCap,useAi,observedAt,profile,history,finance,affordability,terms);
    }
    /** Account facts. */
    public record Profile(int accountAgeMonths, boolean profileComplete, boolean emailVerified) {}

    /** Purchase history with the partner. */
    public record History(int partnerOrders12m, BigDecimal partnerAvgOrderValue, double partnerRefundRate,
                          double partnerOnTimeRatio, int partnerTenureMonths, int totalOrders12m) {}

    /** Legacy finance figures. */
    public record Finance(BigDecimal monthlyIncome, BigDecimal monthlyExpenses, BigDecimal monthlyObligations) {}
}
