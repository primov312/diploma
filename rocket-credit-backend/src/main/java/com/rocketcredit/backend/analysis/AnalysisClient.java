package com.rocketcredit.backend.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Thin HTTP client for the Python analysis service. Every call carries the
 * shared secret in {@code X-Analysis-Token}. Failures become
 * {@link AnalysisUnavailableException}; the caller decides what that means.
 */
@Component
public class AnalysisClient {
    private static final Logger log = LoggerFactory.getLogger(AnalysisClient.class);
    static final String TOKEN_HEADER = "X-Analysis-Token";

    // Short-timeout client for scoring; longer timeout for the AI-backed demo and document analyses.
    private final RestClient http;
    private final RestClient longHttp;

    /** Spring constructor with both HTTP clients. */
    @Autowired
    public AnalysisClient(@Qualifier("analysisRestClient") RestClient analysisRestClient,
                          @Qualifier("analysisLongRestClient") RestClient analysisLongRestClient) {
        this.http = analysisRestClient;
        this.longHttp = analysisLongRestClient;
    }

    /** Test constructor: one client for every call. */
    AnalysisClient(RestClient analysisRestClient) {
        this.http = analysisRestClient;
        this.longHttp = analysisRestClient;
    }

    /** GET /health of the analysis service. */
    public AnalysisHealth health() {
        try {
            var body = http.get().uri("/health").retrieve().body(AnalysisHealth.class);
            if (body == null) throw new AnalysisUnavailableException("analysis /health returned an empty body");
            return body;
        } catch (ResourceAccessException | RestClientResponseException e) {
            throw new AnalysisUnavailableException("analysis /health failed: " + describe(e), e);
        }
    }

    /** Score one feature bundle into a credit decision. */
    public AnalysisDecision score(FeatureBundle bundle) {
        try {
            var body = http.post().uri("/score")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(bundle)
                    .retrieve()
                    .body(AnalysisDecision.class);
            if (body == null) throw new AnalysisUnavailableException("analysis /score returned an empty body");
            return body;
        } catch (ResourceAccessException | RestClientResponseException e) {
            // The bundle is not logged: it carries the customer's derived financial features.
            log.warn("analysis /score failed: {}", describe(e));
            throw new AnalysisUnavailableException("analysis /score failed: " + describe(e), e);
        }
    }

    /** Pure affordability calculation for the given inputs. */
    public AffordabilityResult affordability(AffordabilityRequest request) {
        try {
            var body = http.post().uri("/affordability")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AffordabilityResult.class);
            if (body == null) throw new AnalysisUnavailableException("analysis /affordability returned an empty body");
            return body;
        } catch (ResourceAccessException | RestClientResponseException e) {
            log.warn("analysis /affordability failed: {}", describe(e));
            throw new AnalysisUnavailableException("analysis /affordability failed: " + describe(e), e);
        }
    }

    /** Run a synthetic LOCATION or SOCIAL demo scenario. */
    public JsonNode runDemoAnalysis(String kind, String scenarioId, String declaredDistrict) {
        String route = switch (kind) {
            case "LOCATION" -> "/demo-analysis/location";
            case "SOCIAL" -> "/demo-analysis/social";
            default -> throw new IllegalArgumentException("unsupported demo analysis kind");
        };

        try {
            java.util.Map<String, Object> body = new java.util.HashMap<>();
            body.put("scenarioId", scenarioId);
            if ("LOCATION".equals(kind) && declaredDistrict != null) body.put("declaredDistrict", declaredDistrict);
            JsonNode response = longHttp.post().uri(route).contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new AnalysisUnavailableException("analysis " + route + " returned an empty body");
            return response;
        } catch (ResourceAccessException | RestClientResponseException e) {
            log.warn("analysis {} failed: {}", route, describe(e));
            throw new AnalysisUnavailableException("analysis " + route + " failed: " + describe(e), e);
        }
    }

    /** Social analysis of posts fetched from the owner's connected account; the analysis service stores nothing. */
    public JsonNode runSocialAccountAnalysis(java.util.List<? extends JsonNode> posts) {
        return runSocialAccountAnalysis(posts, "OWNER_ACCOUNT");
    }

    /** {@code dataSource} is OWNER_ACCOUNT (connected profile) or PUBLIC_PAGE (one allowed page read by the collector). */
    public JsonNode runSocialAccountAnalysis(java.util.List<? extends JsonNode> posts, String dataSource) {
        try {
            JsonNode response = longHttp.post().uri("/demo-analysis/social-account").contentType(MediaType.APPLICATION_JSON)
                    .body(java.util.Map.of("posts", posts, "dataSource", dataSource)).retrieve().body(JsonNode.class);
            if (response == null) throw new AnalysisUnavailableException("analysis social-account returned an empty body");
            return response;
        } catch (ResourceAccessException | RestClientResponseException e) {
            log.warn("analysis social-account failed: {}", describe(e));
            throw new AnalysisUnavailableException("analysis social-account failed: " + describe(e), e);
        }
    }

    /** {@code claimed} is the account name and saved address; Jev checks each detail against the uploaded document. */
    public JsonNode extractAddressDocument(String imageData, String mimeType, java.util.Map<String, Object> claimed) {
        try {
            JsonNode response = longHttp.post().uri("/demo-analysis/address")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(java.util.Map.of("imageData", imageData, "mimeType", mimeType, "claimed", claimed))
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new AnalysisUnavailableException("analysis address extraction returned an empty body");
            return response;
        } catch (ResourceAccessException | RestClientResponseException e) {
            log.warn("analysis address extraction failed: {}", describe(e));
            throw new AnalysisUnavailableException("analysis address extraction failed: " + describe(e), e);
        }
    }

    /** {@code claimed} is the requested situation, the account name and the saved address. */
    public JsonNode extractHousingDocument(String imageData, String mimeType, java.util.Map<String, Object> claimed) {
        try {
            JsonNode response = longHttp.post().uri("/demo-analysis/housing")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(java.util.Map.of("imageData", imageData, "mimeType", mimeType, "claimed", claimed))
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new AnalysisUnavailableException("analysis housing extraction returned an empty body");
            return response;
        } catch (ResourceAccessException | RestClientResponseException e) {
            log.warn("analysis housing extraction failed: {}", describe(e));
            throw new AnalysisUnavailableException("analysis housing extraction failed: " + describe(e), e);
        }
    }

    /** Extract synthetic local costs for one demo district. */
    public JsonNode extractLocalCosts(String districtId) {
        try {
            JsonNode response = longHttp.post().uri("/demo-analysis/local-costs")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(java.util.Map.of("districtId", districtId))
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new AnalysisUnavailableException("local-cost extraction returned an empty body");
            return response;
        } catch (ResourceAccessException | RestClientResponseException e) {
            log.warn("local-cost extraction failed: {}", describe(e));
            throw new AnalysisUnavailableException("local-cost extraction failed: " + describe(e), e);
        }
    }

    /** Short error description without response bodies (they may contain customer data). */
    private static String describe(Exception e) {
        if (e instanceof RestClientResponseException r) {
            return "HTTP " + r.getStatusCode().value();
        }
        return e.getClass().getSimpleName();
    }
}
