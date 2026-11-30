// AI-assisted (Claude), 2026: availability checks and the human review result added; reviewed by the author.
package com.rocketcredit.backend.applications;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rocketcredit.backend.analysis.AnalysisClient;
import com.rocketcredit.backend.analysis.AnalysisDecision;
import com.rocketcredit.backend.analysis.FeatureBundle;
import com.rocketcredit.backend.applications.features.FeaturePreparation;
import com.rocketcredit.backend.applications.features.FeatureProviders;
import com.rocketcredit.backend.common.ApiException;
import com.rocketcredit.backend.consents.ConsentPurpose;
import com.rocketcredit.backend.consents.ConsentService;
import com.rocketcredit.backend.partners.PartnerEntity;
import com.rocketcredit.backend.partners.PartnerRepository;
import com.rocketcredit.backend.partners.ProductEntity;
import com.rocketcredit.backend.partners.ProductRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * request -> validate -> prepare features -> score -> save -> read.
 *
 * The analysis call happens outside any database transaction; the save is one transaction.
 * If analysis fails nothing is stored and the caller gets a technical error (503). If the
 * save fails the caller gets a 500 and no decision is shown: a decision is only ever
 * displayed after it exists in the database.
 */
@Service
public class ApplicationService {
    private static final Logger log = LoggerFactory.getLogger(ApplicationService.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final PartnerRepository partners;
    private final ProductRepository products;
    private final CreditApplicationRepository applications;
    private final FeaturePreparation features;
    private final AnalysisClient analysis;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate tx;
    private final JdbcTemplate jdbc;
    private final com.rocketcredit.backend.payments.PaymentLedger ledger;
    private final com.rocketcredit.backend.payments.CreditQuotes quotes;
    private final ConsentService consents;

    public ApplicationService(PartnerRepository partners, ProductRepository products,
                              CreditApplicationRepository applications, FeaturePreparation features,
                              AnalysisClient analysis, ObjectMapper objectMapper, TransactionTemplate tx,
                              JdbcTemplate jdbc, com.rocketcredit.backend.payments.PaymentLedger ledger, com.rocketcredit.backend.payments.CreditQuotes quotes,
                              ConsentService consents) {
        this.ledger=ledger;this.quotes=quotes;this.consents=consents;
        this.partners = partners;
        this.products = products;
        this.applications = applications;
        this.features = features;
        this.analysis = analysis;
        this.objectMapper = objectMapper;
        this.tx = tx;
        this.jdbc = jdbc;
    }

    /** Validate, prepare features, score and save one application; an idempotent retry returns the saved one. */
    public ApplicationDtos.ApplicationDto submit(Long userId, ApplicationDtos.SubmitRequest req, String key) {
        // A retry with the same idempotency key returns the application saved by the first attempt.
        var replay=ledger.replay(userId,key,"APPLICATION",req);
        if(replay!=null)return getForUser(userId,((Number)replay.get("applicationId")).longValue());

        // 0) the customer must have agreed to the processing; the AI estimate needs its own consent
        consents.require(userId, ConsentPurpose.DATA_PROCESSING);
        if (req.useAi()) consents.require(userId, ConsentPurpose.AI_ANALYSIS);

        // 1) validate and resolve partner / product / amount on the server
        PartnerEntity partner = com.rocketcredit.backend.partners.Availability.require(partners.findBySlug(req.partnerSlug())
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_PARTNER", "Unknown partner")));
        ProductEntity product = null;
        BigDecimal amount = req.requestedAmount();
        if (req.productId() != null) {
            product = com.rocketcredit.backend.partners.Availability.require(products.findById(req.productId())
                    .filter(p -> p.getPartnerId().equals(partner.getId()))
                    .orElseThrow(() -> ApiException.badRequest("UNKNOWN_PRODUCT", "Product not found for this partner")));
            if (amount != null && amount.compareTo(product.getPrice()) != 0) {
                throw ApiException.badRequest("AMOUNT_MISMATCH", "Requested amount must equal the product price");
            }
            amount = product.getPrice();
        }
        if (amount == null) {
            throw ApiException.badRequest("AMOUNT_REQUIRED", "requestedAmount is required without a productId");
        }
        amount = amount.setScale(2, RoundingMode.UNNECESSARY);
        if(req.quoteId()==null)throw ApiException.badRequest("QUOTE_REQUIRED","Choose repayment terms and review a quote first.");
        var quote=quotes.get(userId,req.quoteId()); quotes.validate(userId,quote,false);
        if(quote.partnerId()!=partner.getId() || !java.util.Objects.equals(quote.productId(),req.productId()) || new BigDecimal(quote.schedule().principal()).compareTo(amount)!=0)
            throw ApiException.badRequest("QUOTE_MISMATCH","The quote does not match this request.");

        // 2) prepare features (sequential for now; Step 7 adds the parallel implementation)
        OffsetDateTime observedAt = ledger.now();
        var ctx = new FeatureProviders.Context(userId, partner.getId(), observedAt);
        FeaturePreparation.Sections sections = features.prepare(ctx);
        FeatureBundle bundle = FeaturePreparation.toBundle(sections, amount, partner.getAmountCap(), req.useAi(), ctx).withTerms(quotes.terms(quote));

        // 3) score — may throw AnalysisUnavailableException (-> 503, nothing saved)
        AnalysisDecision decision = analysis.score(bundle);

        // 4) save request + snapshot + result atomically

        final ProductEntity resolvedProduct = product;
        final BigDecimal resolvedAmount = amount;
        final java.util.Map<String, Object> consentSnapshot = consents.snapshot(userId);
        var operation = ledger.execute(userId,key,"APPLICATION",req,op -> {
            quotes.validate(userId,quote,false);
            var used=jdbc.queryForList("SELECT id FROM credit_applications WHERE quote_id=?",quote.id());
            if(!used.isEmpty())throw ApiException.conflict("QUOTE_USED","This quote has already been submitted.");
            if (bundle.affordability() != null && bundle.affordability().generation() != null) {
                Long currentGeneration = jdbc.queryForObject(
                        "SELECT generation FROM financial_input_state WHERE user_id=? FOR UPDATE", Long.class, userId);
                if (currentGeneration == null || !currentGeneration.equals(bundle.affordability().generation())) {
                    throw ApiException.conflict("INPUTS_CHANGED", "Financial information changed during review. Refresh the estimate and submit again.");
                }
            }

            // Save the decision together with the quote, snapshot and consents in force.
            var e = new CreditApplicationEntity();
            e.setQuoteId(quote.id());
            e.setUserId(userId);
            e.setPartnerId(partner.getId());
            e.setProductId(resolvedProduct == null ? null : resolvedProduct.getId());
            e.setRequestedAmount(resolvedAmount);
            e.setDecisionStatus(CreditApplicationEntity.DecisionStatus.valueOf(decision.decisionStatus()));
            e.setScore(decision.score().setScale(4, RoundingMode.HALF_UP));
            e.setPossibleAmount(decision.possibleAmount().setScale(2, RoundingMode.HALF_UP));
            e.setReasons(decision.reasons() == null ? List.of() : decision.reasons());
            e.setFactors(objectMapper.convertValue(decision.factors(), MAP));
            e.setFeatureSnapshot(objectMapper.convertValue(bundle, MAP));
            e.setAiRequested(decision.aiRequested());
            e.setAiStatus(CreditApplicationEntity.AiStatus.valueOf(decision.aiStatus()));
            e.setPolicyVersion(decision.policyVersion());
            e.setModelVersion(decision.modelVersion());
            e.setPreparationMode(features.mode());
            e.setObservedAt(observedAt);
            Long savedId = applications.saveAndFlush(e).getId();
            jdbc.update("UPDATE credit_applications SET consent_snapshot=?::jsonb WHERE id=?", toJson(consentSnapshot), savedId);
            return Map.<String,Object>of("applicationId",savedId);
        });


        return getForUser(userId,((Number)operation.get("applicationId")).longValue());
    }

    /** Serialize a value to JSON. */
    private String toJson(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    /** The consents stored with an application. */
    private Map<String, Object> consentOf(Long applicationId) {
        var rows = jdbc.queryForList("SELECT consent_snapshot::text AS c FROM credit_applications WHERE id=?", applicationId);
        if (rows.isEmpty() || rows.getFirst().get("c") == null) return null;
        try { return objectMapper.readValue((String) rows.getFirst().get("c"), MAP); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    /** All applications of a customer, newest first. */
    @Transactional(readOnly = true)
    public List<ApplicationDtos.ApplicationDto> listForUser(Long userId) {
        Map<Long, PartnerEntity> partnerById = partners.findAll().stream()
                .collect(Collectors.toMap(PartnerEntity::getId, Function.identity()));
        Map<Long, ProductEntity> productById = products.findAll().stream()
                .collect(Collectors.toMap(ProductEntity::getId, Function.identity()));
        return applications.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(a -> toDto(a, partnerById.get(a.getPartnerId()),
                        a.getProductId() == null ? null : productById.get(a.getProductId()), false))
                .toList();
    }

    /** 404 for foreign or missing IDs alike. */
    @Transactional(readOnly = true)
    public ApplicationDtos.ApplicationDto getForUser(Long userId, Long id) {
        var a = applications.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Application"));
        var partner = partners.findById(a.getPartnerId()).orElse(null);
        var product = a.getProductId() == null ? null : products.findById(a.getProductId()).orElse(null);
        return toDto(a, partner, product, true);
    }

    /** Build the DTO; also works out whether the customer can still accept the offer. */
    ApplicationDtos.ApplicationDto toDto(CreditApplicationEntity a, PartnerEntity partner, ProductEntity product,
                                                boolean withSnapshot) {
        var quote=a.getQuoteId()==null?null:quotes.get(a.getUserId(),a.getQuoteId());
        var loans=jdbc.queryForList("SELECT id FROM loans WHERE application_id=?",a.getId());
        Long loanId=loans.isEmpty()?null:((Number)loans.getFirst().get("id")).longValue();

        var review=review(a);
        boolean humanApproved=review!=null && "APPROVED".equals(review.get("outcome"));
        boolean canAccept=quote!=null && loanId==null && (a.getDecisionStatus()==CreditApplicationEntity.DecisionStatus.APPROVED || humanApproved);
        String unavailable=null;
        if(canAccept)try{
            if(humanApproved)quotes.validateReviewed(a.getUserId(),quote,(BigDecimal)review.get("approved_amount"));
            else quotes.validate(a.getUserId(),quote,true);
        }catch(ApiException ex){canAccept=false;unavailable=ex.getMessage();}

        String reviewState=a.getDecisionStatus()!=CreditApplicationEntity.DecisionStatus.REVIEW ? null
                : review==null ? "OPEN" : (String)review.get("outcome");

        return new ApplicationDtos.ApplicationDto(
                a.getId(),
                partner == null ? null : partner.getSlug(),
                partner == null ? null : partner.getDisplayName(),
                a.getProductId(),
                product == null ? null : product.getName(),
                a.getRequestedAmount(), a.getCurrency(),
                a.getDecisionStatus().name(), a.getScore(), a.getPossibleAmount(),
                a.getReasons(), a.getFactors(),
                a.isAiRequested(), a.getAiStatus().name(), a.getPolicyVersion(), a.getModelVersion(),
                a.getPreparationMode().name(), a.getObservedAt(), a.getCreatedAt(),
                withSnapshot ? a.getFeatureSnapshot() : null,quote,loanId,canAccept,unavailable,
                withSnapshot ? consentOf(a.getId()) : null,
                reviewState, review==null?null:(String)review.get("note"),
                review==null?null:(BigDecimal)review.get("approved_amount"));
    }

    /** The administrator's decision on a REVIEW application (human intervention), or null while none exists. */
    private Map<String,Object> review(CreditApplicationEntity a) {
        if(a.getDecisionStatus()!=CreditApplicationEntity.DecisionStatus.REVIEW)return null;
        return jdbc.queryForList("SELECT outcome,approved_amount,note FROM application_reviews WHERE application_id=?",a.getId())
                .stream().findFirst().orElse(null);
    }
}
