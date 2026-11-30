package com.rocketcredit.backend.signals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rocketcredit.backend.analysis.AnalysisClient;
import com.rocketcredit.backend.analysis.AnalysisUnavailableException;
import com.rocketcredit.backend.common.ApiException;
import com.rocketcredit.backend.consents.ConsentPurpose;
import com.rocketcredit.backend.consents.ConsentService;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs the location and social analyses as jobs and stores their reports. */
@Service
public class DemoSignalService {
    private final JdbcTemplate jdbc;
    private final AnalysisClient analysis;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;
    private final SocialConnectionService connections;
    private final FacebookClient facebook;
    private final LocationPricingService locationPricing;
    private final com.rocketcredit.backend.affordability.AffordabilityJobs affordabilityJobs;
    private final com.rocketcredit.backend.users.FinancialInputsService finances;
    private final CollectorClient collector;
    private final ConsentService consents;

    public DemoSignalService(JdbcTemplate jdbc, AnalysisClient analysis, ObjectMapper mapper, TransactionTemplate tx,
                             SocialConnectionService connections, FacebookClient facebook, LocationPricingService locationPricing,
                             com.rocketcredit.backend.affordability.AffordabilityJobs affordabilityJobs,
                             com.rocketcredit.backend.users.FinancialInputsService finances,
                             CollectorClient collector, ConsentService consents) {
        this.jdbc = jdbc;
        this.analysis = analysis;
        this.mapper = mapper;
        this.tx = tx;
        this.connections = connections;
        this.facebook = facebook;
        this.locationPricing = locationPricing;
        this.affordabilityJobs = affordabilityJobs; this.finances = finances;
        this.collector = collector; this.consents = consents;
    }

    /** Scenario ID that selects the owner's connected Facebook account instead of a synthetic fixture. */
    public static final String LIVE_SCENARIO = "facebook-live";
    /** Scenario ID that makes the collector read one allowed public page the user named. */
    public static final String PUBLIC_PAGE_SCENARIO = "public-page";

    /** Current demo settings. */
    public DemoSignalDtos.Settings settings(long userId) {
        return tx.execute(status -> {
            ensure(userId);
            return settingsLocked(userId);
        });
    }

    /** Kept for older clients; leaves both demos enabled. */
    public DemoSignalDtos.Settings update(long userId, DemoSignalDtos.UpdateRequest request) {
        // Keep the existing endpoint compatible with older clients; both demos are always enabled.
        return settings(userId);
    }

    /** Run without a source URL. */
    public DemoSignalDtos.RunAccepted run(long userId, String kind, String scenarioId) {
        return run(userId, kind, scenarioId, null);
    }

    /** Run one analysis: deduplicate identical fixture runs, call the analysis service, then store the report. */
    public DemoSignalDtos.RunAccepted run(long userId, String kind, String scenarioId, String sourceUrl) {
        // Digital footprint signals are collected and analysed only after the customer agreed to it.
        consents.require(userId, ConsentPurpose.DIGITAL_FOOTPRINT);

        boolean page = "SOCIAL".equals(kind) && PUBLIC_PAGE_SCENARIO.equals(scenarioId);
        if (page && (sourceUrl == null || sourceUrl.isBlank())) {
            throw ApiException.badRequest("SOURCE_URL_REQUIRED", "Enter the address of the public page to read.");
        }

        boolean live = "SOCIAL".equals(kind) && LIVE_SCENARIO.equals(scenarioId);
        var pricingDataset = "LOCATION".equals(kind) ? locationPricing.activeDataset() : null;
        // Find an identical earlier run, or create a new job.
        RunJob job = tx.execute(status -> {
            ensure(userId);
            var settings = settingsLocked(userId);
            if (live && !connections.status(userId).connected()) {
                throw ApiException.badRequest("SOCIAL_NOT_CONNECTED", "Connect your Facebook account before analyzing it.");
            }
            // A live run reads fresh data each time, so it must not be deduplicated like a fixed fixture.
            String pricingVersion = "LOCATION".equals(kind) ? ":" + (pricingDataset == null ? "no-pricing" : pricingDataset.version()) : "";
            String key = kind + ":" + scenarioId + ":" + settings.permissionGeneration() + pricingVersion + (live || page ? ":" + System.nanoTime() : "");
            List<RunJob> existing = jdbc.query("""
                    SELECT id, permission_generation FROM analysis_jobs
                    WHERE user_id=? AND deduplication_key=?
                    """, (rs, row) -> new RunJob(rs.getLong("id"), rs.getLong("permission_generation"), true), userId, key);
            if (!existing.isEmpty()) return existing.getFirst();
            Long id = jdbc.queryForObject("""
                    INSERT INTO analysis_jobs (user_id, kind, source_revision, permission_generation,
                        state, attempt_count, scenario_id, deduplication_key)
                    VALUES (?, ?, 0, ?, 'RUNNING', 1, ?, ?) RETURNING id
                    """, Long.class, userId, kind, settings.permissionGeneration(), scenarioId, key);
            return new RunJob(id, settings.permissionGeneration(), false);
        });
        if (job.existing()) return existingResult(userId, job.id());

        // The analysis runs outside the transaction; the report is stored only if the permissions did not change meanwhile.
        try {
            String declaredDistrict = jdbc.query("""
                    SELECT d.display_name FROM user_address_state s
                    JOIN user_address_revisions a ON a.user_id=s.user_id AND a.revision=s.current_revision
                    JOIN demo_districts d ON d.district_id=a.district_id WHERE s.user_id=?
                    """, rs -> rs.next() ? rs.getString(1) : null, userId);
            JsonNode raw = live ? runLive(userId) : page ? runPublicPage(sourceUrl) : analysis.runDemoAnalysis(kind, scenarioId, declaredDistrict);
            JsonNode report = "LOCATION".equals(kind) ? locationPricing.enrich(raw, pricingDataset) : raw;
            return tx.execute(status -> {
                var settings = settingsLocked(userId);
                if (settings.permissionGeneration() != job.permissionGeneration()) {
                    jdbc.update("UPDATE analysis_jobs SET state='CANCELLED', completed_at=now() WHERE id=?", job.id());
                    return new DemoSignalDtos.RunAccepted(job.id(), "CANCELLED", null);
                }
                jdbc.update("""
                        INSERT INTO demo_signal_reports (user_id, job_id, kind, scenario_id, permission_generation,
                            report, data_source, analysis_mode)
                        VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                        """, userId, job.id(), kind, scenarioId, job.permissionGeneration(), report.toString(),
                        report.path("dataSource").asText("SYNTHETIC"), report.path("analysisMode").asText("FIXTURE"));
                jdbc.update("UPDATE analysis_jobs SET state='SUCCEEDED', completed_at=now() WHERE id=?", job.id());
                if ("LOCATION".equals(kind)) { finances.current(userId); affordabilityJobs.recalculate(userId); }
                return new DemoSignalDtos.RunAccepted(job.id(), "SUCCEEDED", report);
            });
        // Map failures to clear API errors and mark the job failed.
        } catch (FacebookClient.TokenRejectedException e) {
            fail(job.id(), "SOCIAL_RECONNECT_REQUIRED");
            throw ApiException.conflict("SOCIAL_RECONNECT_REQUIRED", "Facebook no longer accepts the saved login. Reconnect your account.");
        } catch (FacebookClient.PermissionMissingException e) {
            fail(job.id(), "SOCIAL_PERMISSION_REQUIRED");
            throw ApiException.conflict("SOCIAL_PERMISSION_REQUIRED", "Facebook no longer allows access to your posts. Reconnect and allow posts.");
        } catch (ApiException e) {
            fail(job.id(), e.getCode());
            throw e;
        } catch (Exception e) {
            tx.executeWithoutResult(status -> jdbc.update("UPDATE analysis_jobs SET state='FAILED', failure_code='PROVIDER_UNAVAILABLE', completed_at=now() WHERE id=?", job.id()));
            if (e instanceof AnalysisUnavailableException unavailable) throw unavailable;
            throw new AnalysisUnavailableException("demo analysis failed", e);
        }
    }

    /** Read the owner's posts from the connected Facebook account and analyse them. */
    private JsonNode runLive(long userId) {
        String token = connections.token(userId)
                .orElseThrow(() -> ApiException.badRequest("SOCIAL_NOT_CONNECTED", "Connect your Facebook account before analyzing it."));
        return analysis.runSocialAccountAnalysis(facebook.fetchPosts(token));
    }

    /** The collector checks the allow-list and robots.txt; the posts it returns go through the same analysis as account posts. */
    private JsonNode runPublicPage(String sourceUrl) {
        JsonNode collected = collector.collect(sourceUrl.trim());
        JsonNode report = analysis.runSocialAccountAnalysis(collectedPosts(collected), "PUBLIC_PAGE");
        if (report instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
            // Evidence of where the data came from: address, time and the robots.txt decision.
            object.set("collection", collected.path("source"));
        }
        return report;
    }

    /** The posts array from a collector response. */
    private static List<JsonNode> collectedPosts(JsonNode collected) {
        List<JsonNode> posts = new java.util.ArrayList<>();
        collected.path("posts").forEach(posts::add);
        return posts;
    }

    /** Mark a job failed with a code. */
    private void fail(long jobId, String code) {
        tx.executeWithoutResult(status -> jdbc.update(
                "UPDATE analysis_jobs SET state='FAILED', failure_code=?, completed_at=now() WHERE id=? AND state='RUNNING'", code, jobId));
    }

    /** Stored reports of one kind, newest first. */
    public List<JsonNode> reports(long userId, String kind) {
        return jdbc.query("""
                SELECT report::text FROM demo_signal_reports WHERE user_id=? AND kind=?
                ORDER BY created_at DESC LIMIT 20
                """, (rs, row) -> readReport(rs.getString(1)), userId, kind);
    }

    /** The result of an earlier identical run. */
    private DemoSignalDtos.RunAccepted existingResult(long userId, long jobId) {
        List<JsonNode> reports = jdbc.query("SELECT report::text FROM demo_signal_reports WHERE user_id=? AND job_id=?",
                (rs, row) -> readReport(rs.getString(1)), userId, jobId);
        String state = jdbc.queryForObject("SELECT state FROM analysis_jobs WHERE user_id=? AND id=?", String.class, userId, jobId);
        return new DemoSignalDtos.RunAccepted(jobId, state, reports.isEmpty() ? null : reports.getFirst());
    }

    /** Create the settings row if missing. */
    private void ensure(long userId) {
        jdbc.update("INSERT INTO demo_signal_settings (user_id) VALUES (?) ON CONFLICT (user_id) DO NOTHING", userId);
    }

    /** Parse a stored report. */
    private JsonNode readReport(String json) {
        try { return mapper.readTree(json); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    /** Lock and read the settings row. */
    private DemoSignalDtos.Settings settingsLocked(long userId) {
        return jdbc.queryForObject("SELECT location_enabled, social_enabled, permission_generation FROM demo_signal_settings WHERE user_id=? FOR UPDATE",
                (rs, row) -> new DemoSignalDtos.Settings(rs.getBoolean(1), rs.getBoolean(2), rs.getLong(3)), userId);
    }

    /** A claimed or reused job. */
    private record RunJob(long id, long permissionGeneration, boolean existing) {}
}
