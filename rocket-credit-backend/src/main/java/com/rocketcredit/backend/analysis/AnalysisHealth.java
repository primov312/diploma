package com.rocketcredit.backend.analysis;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Mirror of the analysis service's /health response. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AnalysisHealth(String status, String policyVersion, String modelVersion, boolean modelLoaded) {}
