// Response and request shapes of the backend API, shared by every page.

export type Partner = {
  id: number;
  slug: string;
  displayName: string;
  amountCap: number;
  currency: string;
};

export type Product = {
  id: number;
  fixtureId: string;
  name: string;
  description: string;
  category: string;
  imagePath: string;
  imageAlt: string;
  price: number;
  currency: string;
};

export type PartnerDetail = Partner & { products: Product[] };

/** One marketplace entry; the seller is kept because financing limits and history are per seller. */
export type CatalogItem = Omit<Product, 'fixtureId'> & { partnerSlug: string; partnerName: string; partnerAmountCap: number };

// One purchase from the customer's transaction history.
export type Transaction = {
  id: number;
  partnerSlug: string;
  partnerName: string;
  amount: number;
  currency: string;
  occurredOn: string;
  status: 'COMPLETED' | 'REFUNDED';
  paidOnTime: boolean;
  description: string | null;
};

// Legacy financial profile of the customer.
export type FinancialProfile = {
  monthlyIncome: number;
  monthlyExpenses: number;
  monthlyObligations: number;
  profileComplete: boolean;
  emailVerified: boolean;
  syntheticSource: 'FIXTURE' | 'STARTER';
  accountAgeMonths: number;
};

// The customer's declared income, housing and expenses.
export type FinancialInputs = {
  revision: number;
  monthlyNetIncome: number | null;
  housingSituation: 'RENTING' | 'OWNER' | 'FAMILY' | 'OTHER';
  expenseMode: 'AGGREGATE' | 'ITEMIZED' | 'AUTOMATIC';
  housingCost: number | null;
  groceriesCost: number | null;
  utilitiesCost: number | null;
  transportCost: number | null;
  otherLivingCosts: number | null;
  legacyLivingExpenses: number | null;
  monthlyObligations: number;
  source: 'STARTER' | 'FIXTURE' | 'USER_DECLARED' | 'AUTOMATIC';
  updatedAt: string;
};

export type HousingSituation = FinancialInputs['housingSituation'];
export type ExpenseMode = FinancialInputs['expenseMode'];


// Latest affordability estimate, per partner.
export type AffordabilityPartner = { slug: string; cap: number; possibleAmount: number | null };
export type AffordabilityEstimate = {
  status: 'READY' | 'UPDATING' | 'UNAVAILABLE' | 'ERROR';
  calculatedAt: string | null;
  generation: number;
  financialRevision: number;
  formulaVersion: string | null;
  policyVersion: string | null;
  currency: string;
  termMonths: number;
  baseAmount: number | null;
  monthlyPaymentCapacity: number | null;
  breakdown: Record<string, number>;
  partners: AffordabilityPartner[];
  reasons: string[];
  stale: boolean;
  localCostContext?: MonthlyLivingCosts | null;
};
// One monthly point of the affordability history chart.
export type AffordabilityHistoryPoint = {
  month: string;
  calculatedAt: string | null;
  amount: number | null;
  partnerAmounts: Record<string, number | null>;
  formulaVersion: string | null;
  policyVersion: string | null;
  dataSource: string | null;
};
// A background analysis job and its state.
export type AnalysisJob = {
  id: number;
  state: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'SUPERSEDED';
  attemptCount: number;
  failureCode: string | null;
  createdAt: string;
  completedAt: string | null;
};
export type RecalculationAccepted = { status: number; jobId: number };
// The customer's saved address and its verification state.
export type Address = {
  available: boolean; revision: number; countryCode: string | null; city: string | null;
  districtId: string | null; postalCode: string | null; street: string | null;
  building: string | null; unit: string | null; verificationStatus: 'UNVERIFIED' | 'VERIFIED_DEMO' | 'NEEDS_REVIEW' | 'MISMATCH';
  verifiedAt: string | null;
};
// Synthetic local cost figures for a demo district.
export type DistrictCost = {
  districtId: string; displayName: string; city: string; countryCode: string; datasetVersion: string;
  monthlyRent: number; monthlyGroceries: number; citySalaryMonthly: number; salaryBasis: 'GROSS' | 'NET';
  currency: string; sourceLabel: string; observedAt: string; synthetic: boolean;
};
// Result of the AI local-cost extraction.
export type LocalCostExtraction = {
  status: 'EXTRACTED' | 'AI_UNAVAILABLE'; districtId: string; datasetVersion: string; dataSource: string;
  analysisMode: 'FIXTURE' | 'AI'; provider: string; modelVersion: string | null; promptVersion: string;
  monthlyRent: number | null; monthlyGroceries: number | null; citySalaryMonthly: number | null;
  salaryBasis: string | null; currency: string; evidencePassages: string[];
};
// Address, housing and monthly living-cost requests and results.
export type AddressSaveRequest = { expectedRevision: number; countryCode: string; city: string; districtId: string; postalCode: string; street: string; building: string; unit: string | null };
export type AddressSaveResult = { address: Address; generation: number; recalculationJobId: number };
export type HousingVerificationStatus = 'VERIFIED_DEMO' | 'NEEDS_REVIEW' | 'MISMATCH';
export type HousingState = {
  housingSituation: HousingSituation;
  financialRevision: number;
  verified: boolean;
  verifiedAt: string | null;
  lastAttempt: { id: number; claimedSituation: HousingSituation; status: HousingVerificationStatus; checks: string[]; createdAt: string } | null;
};
export type HousingVerification = { id: number; status: HousingVerificationStatus; claimedSituation: HousingSituation; housingSituation: HousingSituation; financialRevision: number; scenarioId: string; dataSource: string; checks: string[]; createdAt: string };
export type AddressVerification = { id: number; addressRevision: number; status: string; scenarioId: string; dataSource: string; checks: string[]; createdAt: string; recalculationJobId: number };
export type PostalCodeDistrict = { postalCode: string; districtId: string; displayName: string; city: string; countryCode: string; sourceUrl: string; retrievedAt: string; datasetVersion: string };
export type MonthlyCostProfile = { revision: number; datasetVersion: string; apartmentSize: number; rentSharers: number; groceryQuantities: Record<string, number | string>; otherSpending: number; source: 'DEMO_DEFAULT' | 'USER_DECLARED' };
export type MonthlyGroceryProduct = { id: string; label: string; description: string; unit: 'KG' | 'LITRE' | 'ITEM'; packageQuantity: string; packagePrice: string; unitPrice: string; sourceUrl: string; retrievedAt: string; observedAt: string | null };
export type ActivityForecast = { available: boolean; dataSource: string; forecastDays: number; baselineDatasetVersion?: string; reportDatasetVersion?: string; reportId?: number; method: string; reason: string; observationDays: number; pricedVisits: number; historySufficient: boolean; baselineMonthly: number; monthlyAmount: number; items: { category: string; baselineMonthly: number; historyMonthly?: number; monthlyAmount: number; defaultMonthlyVisits?: number; historyVisitCount: number; sourceUrl: string; unit: string; unitPrice: number; retrievedAt: string; method: string }[] };
export type MonthlyLivingCosts = {
  methodVersion?: string; activityForecast?: ActivityForecast; suppliedExpenseFloorHuf?: number;
  available: boolean; unavailableReason?: string; eligible: boolean; currency: 'HUF'; hufPerUsd: number;
  profile?: MonthlyCostProfile; groceries?: MonthlyGroceryProduct[]; district?: PostalCodeDistrict;
  housing?: { observedAt: string; retrievedAt: string; sourceUrl: string };
  datasetVersion?: string; housingDatasetVersion?: string; coff?: number; rentPerM2?: number;
  monthlyRent?: number; monthlyGroceries?: number; monthlyOther?: number; monthlyTotal?: number;
  rentApplies?: boolean; housingSituation?: string; addressRevision?: number; verificationStatus?: string; recalculationJobId?: number;
};
export type MonthlyCostDraft = { apartmentSize: string; rentSharers: number; groceryQuantities?: Record<string, string>; otherSpending?: string; postalCode?: string; expectedRevision?: number; refreshDataset?: boolean };
// Demo signal (location / social) settings and reports.
export type DemoSignalSettings = { locationEnabled: boolean; socialEnabled: boolean; permissionGeneration: number };
export type DemoSignalReport = Record<string, unknown>;

// Estimated price of one venue category in a district.
export type LocationVisitPricing = {
  districtId: string;
  category: 'GROCERY' | 'LIBRARY' | 'GYM' | 'CAFE' | 'STARBUCKS';
  coff: number;
  baselinePrice: number;
  estimatedPrice: number;
  currency: 'HUF';
  unit: 'BASKET' | 'YEAR' | 'ENTRY' | 'DRINK';
  description: string;
  sourceUrl: string;
  observedAt: string | null;
  retrievedAt: string;
  evidence: { channel: string; components?: { id: string; description: string; price: string; sourceUrl: string }[] };
};

// Pricing context attached to a location report.
export type LocationReportPricing = {
  available: boolean;
  method: string;
  datasetVersion?: string;
  housingObservedAt?: string;
  housingRetrievedAt?: string;
  districtAverage?: number;
  sourceUrl?: string;
  currency?: 'HUF';
};
// Facebook connection and consent state.
export type SocialConnection = { configured: boolean; connected: boolean; provider: string | null; displayName: string | null; connectedAt: string | null; expiresAt: string | null };
export type ConsentPurpose = 'DATA_PROCESSING' | 'AI_ANALYSIS' | 'DIGITAL_FOOTPRINT';
export type ConsentItem = {
  purpose: ConsentPurpose; title: string; text: string; requiredForCredit: boolean;
  granted: boolean; current: boolean; source: 'USER' | 'DEMO_FIXTURE' | null; decidedAt: string | null;
};
export type ConsentView = { policyVersion: string; consents: ConsentItem[] };
export type DemoSignalRun = { jobId: number; state: string; report: DemoSignalReport | null };

// Credit decision outcome and AI usage.
export type DecisionStatus = 'APPROVED' | 'REJECTED' | 'REVIEW';
export type AiStatus = 'NOT_REQUESTED' | 'UNAVAILABLE' | 'APPLIED';

// Score, weight and explanation of one decision factor.
export type Factor = {
  score: number | null;
  weight: number;
  reasons: string[];
  details: Record<string, number | string | boolean | null>;
};

// A credit application with its decision and explanation.
export type Application = {
  quote?: import('./payments').CreditQuote | null;
  loanId?: number | null;
  canAccept?: boolean;
  acceptanceUnavailableReason?: string | null;
  id: number;
  partnerSlug: string;
  partnerName: string;
  productId: number | null;
  productName: string | null;
  requestedAmount: number;
  currency: string;
  decisionStatus: DecisionStatus;
  score: number;
  possibleAmount: number;
  reasons: string[];
  factors: Record<string, Factor>;
  aiRequested: boolean;
  aiStatus: AiStatus;
  policyVersion: string;
  modelVersion: string | null;
  preparationMode: 'SEQUENTIAL' | 'PARALLEL';
  observedAt: string;
  createdAt: string;
  featureSnapshot?: Record<string, unknown>;
  /** consents in force when the decision was made (detail view only; absent on older applications) */
  consent?: Record<string, unknown> | null;
  /** Human review of a REVIEW decision: OPEN until an administrator decides; null for automated decisions. */
  reviewState?: 'OPEN' | 'APPROVED' | 'REJECTED' | null;
  reviewNote?: string | null;
  reviewApprovedAmount?: number | null;
};

// Request body for submitting a credit application.
export type SubmitApplication = {
  quoteId: number;
  partnerSlug: string;
  requestedAmount?: number;
  productId?: number;
  useAi: boolean;
};
