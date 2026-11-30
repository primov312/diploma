package com.rocketcredit.backend.affordability;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rocketcredit.backend.analysis.AffordabilityRequest;
import com.rocketcredit.backend.analysis.AnalysisClient;
import com.rocketcredit.backend.analysis.AnalysisUnavailableException;
import com.rocketcredit.backend.common.ApiException;
import com.rocketcredit.backend.partners.PartnerRepository;
import com.rocketcredit.backend.users.FinancialInputsDto;
import com.rocketcredit.backend.users.FinancialInputsService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Bounded database-backed worker. Leases recover jobs left RUNNING by a restart. */
@Component
public class AffordabilityJobWorker {
    private static final Logger log = LoggerFactory.getLogger(AffordabilityJobWorker.class);
    private static final BigDecimal MAX_MONEY = new BigDecimal("9999999999.99");
    private static final TypeReference<Map<String, BigDecimal>> BREAKDOWN = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final com.rocketcredit.backend.payments.LoanObligations obligations;
    private final com.rocketcredit.backend.payments.RepaymentCalculator pricing;
    private final com.rocketcredit.backend.address.MonthlyCostResolver costs;
    private final FinancialInputsService inputs;
    private final PartnerRepository partners;
    private final AnalysisClient analysis;
    private final ObjectMapper mapper;
    private final TransactionTemplate transactions;

    public AffordabilityJobWorker(JdbcTemplate jdbc, FinancialInputsService inputs,
                                  PartnerRepository partners, AnalysisClient analysis, ObjectMapper mapper,
                                  TransactionTemplate transactions, com.rocketcredit.backend.address.MonthlyCostResolver costs, com.rocketcredit.backend.payments.LoanObligations obligations, com.rocketcredit.backend.payments.RepaymentCalculator pricing) {
        this.obligations=obligations;this.pricing=pricing;
        this.jdbc = jdbc;
        this.costs = costs;
        this.inputs = inputs;
        this.partners = partners;
        this.analysis = analysis;
        this.mapper = mapper;
        this.transactions = transactions;
    }

    /** Process up to four queued jobs per poll. */
    @Scheduled(fixedDelayString = "${rocket.affordability.poll-delay:1000}")
    public void poll() {
        for (int count = 0; count < 4; count++) {
            JobRow job = claim();
            if (job == null) return;
            calculate(job);
        }
    }

    /** Claim the next job in its own transaction. */
    protected JobRow claim() {
        return transactions.execute(status -> claimLocked());
    }

    /** Lock the next due job; outdated jobs are superseded and jobs out of attempts fail. */
    private JobRow claimLocked() {
        var jobs = jdbc.query("""
                SELECT id, user_id, generation, financial_revision, attempt_count
                FROM affordability_jobs
                WHERE state = 'QUEUED' OR (state = 'RUNNING' AND lease_until < now())
                ORDER BY id FOR UPDATE SKIP LOCKED LIMIT 1
                """, (rs, row) -> new JobRow(rs.getLong("id"), rs.getLong("user_id"),
                rs.getLong("generation"), rs.getInt("financial_revision"), rs.getInt("attempt_count")));

        if (jobs.isEmpty()) return null;
        JobRow job = jobs.getFirst();
        Long currentGeneration = jdbc.queryForObject(
                "SELECT generation FROM financial_input_state WHERE user_id = ?", Long.class, job.userId());
        if (currentGeneration == null || currentGeneration.longValue() != job.generation()) {
            jdbc.update("UPDATE affordability_jobs SET state='SUPERSEDED', completed_at=now() WHERE id=?", job.id());
            return job.withState("SUPERSEDED");
        }

        if (job.attemptCount() >= 3) {
            jdbc.update("UPDATE affordability_jobs SET state='FAILED', failure_code='RETRY_EXHAUSTED', completed_at=now() WHERE id=?", job.id());
            return job.withState("FAILED");
        }
        jdbc.update("UPDATE affordability_jobs SET state='RUNNING', attempt_count=attempt_count+1, lease_until=now()+interval '45 seconds' WHERE id=?", job.id());
        return job;
    }

    /** Ask the analysis service for an estimate and store it together with the per-partner amounts. */
    private void calculate(JobRow job) {
        if (job.terminal()) return;
        try {
            FinancialInputsDto input = inputs.current(job.userId());
            var reference = costs.references(costs.currentContext(job.userId(), job.generation()));
            AffordabilityRequest.Inputs requestInputs = new AffordabilityRequest.Inputs(
                    input.monthlyNetIncome(), input.housingSituation(), input.expenseMode(), input.housingCost(),
                    input.groceriesCost(), input.utilitiesCost(), input.transportCost(), input.otherLivingCosts(),
                    input.legacyLivingExpenses(), input.monthlyObligations().add(obligations.monthly(job.userId())), reference.rent(), reference.groceries(), reference.other(),
                    reference.eligible(), MAX_MONEY,
                    input.revision(), job.generation());

            var result = analysis.affordability(new AffordabilityRequest(requestInputs,pricing.terms("MONTH",6)));
            if (result.baseAmount() != null && result.baseAmount().compareTo(MAX_MONEY) > 0) {
                fail(job.id(), "CALCULATED_AMOUNT_OVERFLOW", false);
                return;
            }
            // Limit the estimate by each partner's credit cap.
            List<AffordabilityDtos.PartnerAmount> partnerAmounts = new ArrayList<>();
            for (var partner : partners.findAll()) {
                BigDecimal amount = result.baseAmount() == null ? null : result.baseAmount().min(partner.getAmountCap())
                        .setScale(2, RoundingMode.DOWN);
                partnerAmounts.add(new AffordabilityDtos.PartnerAmount(partner.getSlug(), partner.getAmountCap(), amount));
            }
            save(job, result, partnerAmounts);
        } catch (ApiException | AnalysisUnavailableException e) {
            log.warn("affordability job {} attempt failed: {}", job.id(), e.getMessage());
            fail(job.id(), "ANALYSIS_UNAVAILABLE", true);
        } catch (Exception e) {
            log.error("affordability job {} failed", job.id(), e);
            fail(job.id(), "CALCULATION_FAILED", true);
        }
    }

    /** Store the result in a transaction. */
    protected void save(JobRow job, com.rocketcredit.backend.analysis.AffordabilityResult result,
                        List<AffordabilityDtos.PartnerAmount> partnerAmounts) throws Exception {
        transactions.executeWithoutResult(status -> {
            try {
                saveLocked(job, result, partnerAmounts);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** Store the snapshot unless a newer generation exists, and mark the job done. */
    private void saveLocked(JobRow job, com.rocketcredit.backend.analysis.AffordabilityResult result,
                            List<AffordabilityDtos.PartnerAmount> partnerAmounts) throws Exception {
        Long generation = jdbc.queryForObject("SELECT generation FROM financial_input_state WHERE user_id=?", Long.class, job.userId());
        if (generation == null || generation.longValue() != job.generation()) {
            jdbc.update("UPDATE affordability_jobs SET state='SUPERSEDED', completed_at=now(), lease_until=NULL WHERE id=?", job.id());
            return;
        }

        jdbc.update("""
                INSERT INTO affordability_snapshots (user_id, generation, financial_revision, formula_version,
                    policy_version, base_amount, monthly_payment_capacity, breakdown, partners, reasons, data_source, local_cost_context)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?::jsonb)
                ON CONFLICT (user_id, generation, formula_version) DO NOTHING
                """, job.userId(), job.generation(), job.revision(), result.formulaVersion(), result.policyVersion(),
                result.baseAmount(), result.monthlyPaymentCapacity(), mapper.writeValueAsString(result.breakdown()),
                mapper.writeValueAsString(partnerAmounts), mapper.writeValueAsString(result.reasons()), inputSource(job.userId()), costs.currentContext(job.userId(), job.generation()).toString());
        jdbc.update("UPDATE affordability_jobs SET state='SUCCEEDED', completed_at=now(), lease_until=NULL WHERE id=?", job.id());
    }

    /** Mark a job failed; retryable failures are queued again until 3 attempts. */
    protected void fail(long id, String code, boolean retryable) {
        transactions.executeWithoutResult(status -> jdbc.update("""
                UPDATE affordability_jobs SET state = CASE WHEN ? AND attempt_count < 3 THEN 'QUEUED' ELSE 'FAILED' END,
                    failure_code=?, completed_at=CASE WHEN ? AND attempt_count < 3 THEN NULL ELSE now() END,
                    lease_until=NULL WHERE id=?
                """, retryable, code, retryable, id));
    }

    /** Where the financial inputs came from (fixture, starter or user). */
    private String inputSource(long userId) {
        String source = jdbc.queryForObject("""
                SELECT r.source FROM financial_input_state s JOIN financial_input_revisions r
                  ON r.user_id=s.user_id AND r.revision=s.current_revision WHERE s.user_id=?
                """, String.class, userId);
        return "USER_DECLARED".equals(source) ? "USER_DECLARED" : "SYNTHETIC";
    }


    /** One claimed job. */
    public record JobRow(long id, long userId, long generation, int revision, int attemptCount, String state) {
        JobRow(long id, long userId, long generation, int revision, int attemptCount) {
            this(id, userId, generation, revision, attemptCount, "RUNNING");
        }
        JobRow withState(String value) { return new JobRow(id, userId, generation, revision, attemptCount, value); }
        boolean terminal() { return !"RUNNING".equals(state); }
    }
}
