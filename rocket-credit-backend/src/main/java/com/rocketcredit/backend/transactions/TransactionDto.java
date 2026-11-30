package com.rocketcredit.backend.transactions;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One purchase as returned by the API. */
public record TransactionDto(Long id, String partnerSlug, String partnerName, BigDecimal amount, String currency,
                             LocalDate occurredOn, String status, boolean paidOnTime, String description) {}
