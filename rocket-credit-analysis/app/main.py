# app/main.py
"""Rocket Credit - stateless credit analysis.

    GET  /health   liveness + policy/model versions (no auth; used by Compose)
    GET  /policy   the active versioned policy (auth)
    POST /score    validated feature bundle -> explained decision (auth)

The service keeps no state between requests. The Java backend owns
persistence and sends only derived, non-identifying features.
"""
from __future__ import annotations

import hmac
from functools import lru_cache
from decimal import Decimal, ROUND_HALF_UP
from typing import Optional

from fastapi import Depends, FastAPI, Header, HTTPException, status

from app.ai import Model, load_model, predict
from app.analyses import jev
from app.analyses.address import AddressExtraction, AddressImageRequest, extract_address_image
from app.analyses.housing import HousingDocumentExtraction, HousingDocumentRequest, extract_housing_document
from app.analyses.local_costs import LocalCostExtraction, LocalCostRequest, extract_local_costs
from app.analyses.location import LocationReport, LocationRequest, analyze_location
from app.analyses.social import ScenarioRequest, SocialAccountRequest, SocialReport, analyze_posts, analyze_social
from app.logging import get_logger, log_decision
from app.models import AffordabilityRequest, AffordabilityResponse, ScoreRequest, ScoreResponse
from app.policy import Policy, load_policy
from app.rules.combiner import combine
from app.rules.affordability_v2 import calculate_affordability
from app.settings import Settings

# FastAPI application and its JSON logger.
app = FastAPI(title="Rocket Credit - Credit Analysis", version="2.0.0")
logger = get_logger("credit-analysis")


# Settings are read from the environment once and cached.
@lru_cache
def get_settings() -> Settings:
    return Settings()


# The active credit policy, loaded once from the policy file.
@lru_cache
def get_policy() -> Policy:
    return load_policy(get_settings().policy_path)


# The trained model, loaded once; None when it is missing or broken.
@lru_cache
def get_model() -> Optional[Model]:
    """Trusted local artifact only; a missing file simply disables AI (rules keep working)."""
    try:
        model = load_model(get_settings().model_path)
    except Exception as e:  # corrupt artifact must not take the rules down
        logger.error("model artifact could not be loaded: %s", e)
        return None
    if model is None:
        logger.warning("no model artifact at %s; AI requests fall back to rules", get_settings().model_path)
    return model


# Dependency that checks the shared backend token on protected endpoints.
def require_token(
    x_analysis_token: Optional[str] = Header(default=None),
    cfg: Settings = Depends(get_settings),
) -> None:
    """Simple backend-to-analysis authentication: a shared secret from the
    environment, compared in constant time. The analysis port is not published
    outside the Compose network, so this only guards against another container
    or a misconfigured deployment."""
    if not cfg.shared_secret:
        return
    if x_analysis_token is None or not hmac.compare_digest(x_analysis_token, cfg.shared_secret):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="invalid analysis token")


# Liveness check with the active policy and model versions.
@app.get("/health")
def health(policy: Policy = Depends(get_policy), model: Optional[Model] = Depends(get_model),
           cfg: Settings = Depends(get_settings)):
    return {
        "status": "ok",
        "policyVersion": policy.version,
        "modelVersion": model.version if model else None,
        "modelLoaded": model is not None,
        "demoProviderMode": cfg.demo_provider_mode.upper(),
        "aiProvider": "JEV",
        "aiModel": cfg.typesafe_model,
        "aiConfigured": jev.configured(cfg),
    }


# Return the active policy as JSON.
@app.get("/policy", dependencies=[Depends(require_token)])
def read_policy(policy: Policy = Depends(get_policy)):
    return policy.as_dict()


# Score a credit request: rules always, plus the AI model when the request asks for it.
@app.post("/score", response_model=ScoreResponse, dependencies=[Depends(require_token)])
def score(req: ScoreRequest, policy: Policy = Depends(get_policy),
          model: Optional[Model] = Depends(get_model)) -> ScoreResponse:
    if req.affordability is not None and policy.version == "rules-v1" and req.repaymentTerms is None:
        req = req.model_copy(update={"affordability": None})

    ai = None
    if req.useAi and model is not None:
        try:
            ai = predict(model, req)
        except Exception as e:  # e.g. a section is missing -> rules only, recorded as UNAVAILABLE
            logger.warning("ai inference failed, using rules only: %s", e)
    # when useAi is False the model is never invoked

    result = combine(req, policy, ai=ai)
    log_decision(logger, request=req, result=result)
    return result


# Estimate affordability; older policies use the v1 formula for the final amount.
@app.post("/affordability", response_model=AffordabilityResponse, dependencies=[Depends(require_token)])
def affordability(req: AffordabilityRequest, policy: Policy = Depends(get_policy)) -> AffordabilityResponse:
    """Pure version-dispatched estimate. It does not invoke or modify the risk model."""
    if req.repaymentTerms is not None or policy.version in ("rules-v2", "rules-v3", "rules-v4"):
        return calculate_affordability(req.inputs, policy.version, req.repaymentTerms)

    resolved = calculate_affordability(req.inputs, policy.version)
    if resolved.baseAmount is None:
        return resolved.model_copy(update={"formulaVersion": "affordability-v1"})

    income = resolved.breakdown["income"]
    expenses = resolved.breakdown["effectiveExpenses"]
    obligations = resolved.breakdown["obligations"]
    disposable = max(Decimal("0"), income - expenses - obligations)
    base = (disposable * Decimal(str(policy.affordability["demoMultiplier"]))).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
    partner = min(base, req.inputs.partnerCap).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)

    return AffordabilityResponse(
        formulaVersion="affordability-v1", policyVersion=policy.version, termMonths=6,
        baseAmount=base, partnerAmount=partner,
        monthlyPaymentCapacity=(base / Decimal("6")).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP),
        breakdown=resolved.breakdown, reasons=resolved.reasons,
    )


# Summarise a synthetic location scenario.
@app.post("/demo-analysis/location", response_model=LocationReport, dependencies=[Depends(require_token)])
def location_analysis(req: LocationRequest) -> LocationReport:
    try:
        return analyze_location(req.scenarioId, req.declaredDistrict)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="unknown synthetic location scenario") from exc


# Analyse a synthetic social scenario.
@app.post("/demo-analysis/social", response_model=SocialReport, dependencies=[Depends(require_token)])
def social_analysis(req: ScenarioRequest, cfg: Settings = Depends(get_settings)) -> SocialReport:
    try:
        return analyze_social(req.scenarioId, cfg)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="unknown synthetic social scenario") from exc


# Analyse real posts fetched by the backend.
@app.post("/demo-analysis/social-account", response_model=SocialReport, dependencies=[Depends(require_token)])
def social_account_analysis(req: SocialAccountRequest, cfg: Settings = Depends(get_settings)) -> SocialReport:
    """Analyze posts the backend fetched from the owner's connected account or from an allowed public page.
    Nothing is stored here."""
    scenario = "public-page" if req.dataSource == "PUBLIC_PAGE" else "facebook-live"
    return analyze_posts(scenario, [post.model_dump() for post in req.posts], cfg, req.dataSource)


# Check an uploaded address document against the saved address.
@app.post("/demo-analysis/address", response_model=AddressExtraction, dependencies=[Depends(require_token)])
def address_analysis(req: AddressImageRequest, cfg: Settings = Depends(get_settings)) -> AddressExtraction:
    try:
        return extract_address_image(req.imageData, req.mimeType, req.claimed, cfg)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc


# Check an uploaded housing document against the requested housing situation.
@app.post("/demo-analysis/housing", response_model=HousingDocumentExtraction, dependencies=[Depends(require_token)])
def housing_document_analysis(req: HousingDocumentRequest, cfg: Settings = Depends(get_settings)) -> HousingDocumentExtraction:
    try:
        return extract_housing_document(req.imageData, req.mimeType, req.claimed, cfg)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc


# Read local living costs for a demo district.
@app.post("/demo-analysis/local-costs", response_model=LocalCostExtraction, dependencies=[Depends(require_token)])
def local_cost_analysis(req: LocalCostRequest, cfg: Settings = Depends(get_settings)) -> LocalCostExtraction:
    try:
        return extract_local_costs(req.districtId, cfg)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="unknown synthetic district") from exc
