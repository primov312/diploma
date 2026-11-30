package com.rocketcredit.backend.analysis;

import java.math.BigDecimal;

/** Versioned input contract for the pure affordability calculation endpoint. */
public record AffordabilityRequest(Inputs inputs, com.rocketcredit.backend.payments.RepaymentCalculator.Terms repaymentTerms) {
    /** Request without repayment terms (the default 6-month estimate). */
    public AffordabilityRequest(Inputs inputs) { this(inputs,null); }
    /** Income, housing, expenses, district references and caps for one calculation. */
    public record Inputs(
            BigDecimal monthlyNetIncome,
            String housingSituation,
            String expenseMode,
            BigDecimal housingCost,
            BigDecimal groceriesCost,
            BigDecimal utilitiesCost,
            BigDecimal transportCost,
            BigDecimal otherLivingCosts,
            BigDecimal legacyLivingExpenses,
            BigDecimal monthlyObligations,
            BigDecimal districtRentReference,
            BigDecimal districtGroceryReference,
            BigDecimal districtOtherReference,
            boolean referencesEligible,
            BigDecimal partnerCap,
            Integer financialRevision,
            Long generation
    ) {}
}
