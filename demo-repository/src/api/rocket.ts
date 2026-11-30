import { api, apiMultipart } from './client';
import type { MonthlyCostDraft, MonthlyLivingCosts, PostalCodeDistrict } from './types';
import type { ConsentPurpose, ConsentView, Address, AddressSaveRequest, CatalogItem, AddressSaveResult, AddressVerification, AffordabilityEstimate, AffordabilityHistoryPoint, AnalysisJob, Application, DemoSignalReport, DemoSignalRun, DemoSignalSettings, DistrictCost, SocialConnection, FinancialInputs, FinancialProfile, HousingSituation, HousingState, HousingVerification, LocalCostExtraction, Partner, PartnerDetail, RecalculationAccepted, SubmitApplication, Transaction } from './types';

// Partner stores and their product lists.
export const partnersApi = {
  list: () => api<Partner[]>('/api/partners'),
  get: (slug: string) => api<PartnerDetail>(`/api/partners/${encodeURIComponent(slug)}`),
};

// Marketplace catalog across all sellers.
export const catalogApi = {
  list: () => api<CatalogItem[]>('/api/catalog'),
};

// The signed-in customer's own data: finances, address, housing, living costs and demo signals.
export const meApi = {
  profile: () => api<FinancialProfile>('/api/me/profile'),
  financialInputs: () => api<FinancialInputs>('/api/me/financial-inputs'),
  affordability: () => api<AffordabilityEstimate>('/api/me/affordability'),
  affordabilityHistory: (months = 12) =>
    api<AffordabilityHistoryPoint[]>(`/api/me/affordability/history?months=${months}`),
  recalculate: () => api<RecalculationAccepted>('/api/me/affordability/recalculate', { method: 'POST' }),
  analysisJob: (id: number) => api<AnalysisJob>(`/api/me/analysis-jobs/${id}`),
  address: () => api<Address>('/api/me/address'),
  postalCodeDistrict: (postalCode: string) => api<PostalCodeDistrict>(`/api/address/postal-code?postalCode=${encodeURIComponent(postalCode)}`),
  monthlyLivingCosts: () => api<MonthlyLivingCosts>('/api/me/monthly-living-costs'),
  previewMonthlyLivingCosts: (body: MonthlyCostDraft) => api<MonthlyLivingCosts>('/api/me/monthly-living-costs/preview', { method: 'POST', body }),
  saveMonthlyLivingCosts: (body: MonthlyCostDraft) => api<MonthlyLivingCosts>('/api/me/monthly-living-costs', { method: 'PUT', body }),
  saveAddress: (body: AddressSaveRequest) => api<AddressSaveResult>('/api/me/address', { method: 'PUT', body }),
  districts: () => api<DistrictCost[]>('/api/local-costs'),
  researchLocalCosts: (districtId: string) =>
    api<LocalCostExtraction>(`/api/me/local-costs/research?districtId=${encodeURIComponent(districtId)}`, { method: 'POST' }),
  housing: () => api<HousingState>('/api/me/housing'),
  changeHousing: (expectedRevision: number, housingSituation: HousingSituation, file: File) =>
    apiMultipart<HousingVerification>('/api/me/housing/verifications', file, { expectedRevision: String(expectedRevision), housingSituation }),
  uploadAddressEvidence: (addressRevision: number, file: File) =>
    apiMultipart<AddressVerification>('/api/me/address/verifications', file, { addressRevision: String(addressRevision) }),
  demoSignalSettings: () => api<DemoSignalSettings>('/api/me/demo-signals/settings'),
  updateDemoSignalSettings: (body: Pick<DemoSignalSettings, 'locationEnabled' | 'socialEnabled'>) =>
    api<DemoSignalSettings>('/api/me/demo-signals/settings', { method: 'PUT', body }),
  runLocation: (scenarioId: string) => api<DemoSignalRun>('/api/me/demo-signals/location-runs', { method: 'POST', body: { scenarioId } }),
  runSocial: (scenarioId: string, sourceUrl?: string) => api<DemoSignalRun>('/api/me/demo-signals/social-runs', { method: 'POST', body: sourceUrl ? { scenarioId, sourceUrl } : { scenarioId } }),
  socialConnection: () => api<SocialConnection>('/api/me/social-connection'),
  startFacebookConnect: () => api<{ authorizeUrl: string }>('/api/me/social-connection/facebook/start', { method: 'POST' }),
  disconnectSocial: () => api<void>('/api/me/social-connection', { method: 'DELETE' }),
  demoSignalReports: (kind: 'LOCATION' | 'SOCIAL') =>
    api<DemoSignalReport[]>(`/api/me/demo-signals/reports?kind=${kind}`),
};

// Read and change the customer's consents.
export const consentsApi = {
  get: () => api<ConsentView>('/api/me/consents'),
  set: (purpose: ConsentPurpose, granted: boolean) => api<ConsentView>(`/api/me/consents/${purpose}`, { method: 'PUT', body: { granted } }),
};

// The customer's past purchases, optionally for one partner.
export const transactionsApi = {
  list: (partnerSlug?: string) =>
    api<Transaction[]>(partnerSlug ? `/api/transactions?partner=${encodeURIComponent(partnerSlug)}` : '/api/transactions'),
};

// Credit applications: list, detail and submit.
export const applicationsApi = {
  list: () => api<Application[]>('/api/applications'),
  get: (id: number | string) => api<Application>(`/api/applications/${id}`),
  submit: (body: SubmitApplication, key: string) => api<Application>('/api/applications', { method: 'POST', body, idempotencyKey: key }),
};
