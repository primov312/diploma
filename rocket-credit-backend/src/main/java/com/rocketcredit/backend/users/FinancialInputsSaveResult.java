package com.rocketcredit.backend.users;

/** Saved inputs plus the generation and job of the queued recalculation. */
public record FinancialInputsSaveResult(FinancialInputsDto inputs, long generation, long recalculationJobId) {}
