export interface DashboardKpis {
  totalConsents: number;
  activeConsents: number;
  revokedConsents: number;
  revocationRatePct: number;
  totalPayments: number;
  acceptedPayments: number;
  rejectedPayments: number;
  avgLatencyMs: number;
  p95LatencyMs: number;
  currency: string;
  generatedAt: string;
}

export interface DashboardConsentSummary {
  consentId: string;
  tppId: string;
  psuId: string;
  status: string;
  currency: string;
  perPaymentCapAmount: number;
  monthlyCapAmount: number;
  spentThisMonthAmount: number;
  remainingMonthlyCapAmount: number;
  expiresAt: string;
  revokedAt?: string | null;
}

export interface DashboardPaymentRequest {
  consentId: string;
  amount: number;
  currency: string;
  payeeName: string;
  payeeIban?: string | null;
}

export interface DashboardPaymentOutcome {
  paymentId: string;
  consentId: string;
  status: string;
  amount: number;
  currency: string;
  payeeName: string;
  remainingMonthlyCapAmount: number;
  createdAt: string;
  interactionId?: string;
}

export interface OfJ1ProvisionRequest {
  tppName: string;
  requestedScopes: string;
  riskScore: number;
  reviewer: string;
  reviewerDecision: string;
  evidence: Array<{ evidenceType: string; reference: string }>;
}

export interface OfJ1ProvisionResponse {
  applicationId: string;
  clientId: string | null;
  admissionStatus: string;
}

export interface OfJ1ConsentResponse {
  consentId: string;
  scope: string;
  status: string;
  requiresReauthentication: boolean;
}

export interface AispAccountsEnvelope {
  Data: {
    Account: Array<{
      AccountId: string;
      Currency: string;
      AccountType: string;
      Nickname: string;
    }>;
  };
}

export interface AispBalancesEnvelope {
  Data: {
    Balance: Array<{
      AccountId: string;
      Type: string;
      Amount: { Amount: string; Currency: string };
    }>;
  };
}

export interface AispTransactionsEnvelope {
  Data: {
    Transaction: Array<{
      TransactionId: string;
      AccountId: string;
      Status: string;
      Amount: { Amount: string; Currency: string };
    }>;
  };
}

export interface VrpMandateRequest {
  maxSinglePaymentAmount: number;
  periodicLimitAmount: number;
  currency: string;
  creditorAllowList: string[];
}

export interface VrpMandateResponse {
  consentId: string;
  maxSinglePaymentAmount: number;
  periodicLimitAmount: number;
  spentInPeriod: number;
  remainingPeriodicLimit: number;
  currency: string;
  creditorAllowList: string[];
  version: number;
}

export interface VrpBillPaymentRequest {
  creditorId: string;
  billReference: string;
  amount: number;
  currency: string;
}

export interface VrpBillPaymentResponse {
  paymentId: string;
  consentId: string;
  idempotencyKey: string;
  creditorId: string;
  billReference: string;
  amount: number;
  currency: string;
  status: string;
  hitlRequired: boolean;
  hitlApprovedBy?: string | null;
  disputeReason?: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface VrpPaymentListResponse {
  items: VrpBillPaymentResponse[];
  count: number;
}

export type BulkFileFormat = 'CSV' | 'JSON' | 'PAIN_001';

export interface BulkPaymentItemInput {
  itemId: string;
  creditorName: string;
  creditorIban: string;
  amount: number;
  currency: string;
}

export interface PrepareBulkBatchRequest {
  batchReference: string;
  fileFormat: BulkFileFormat;
  declaredFileHash: string;
  items: BulkPaymentItemInput[];
}

export interface BulkPaymentItemResponse {
  itemId: string;
  creditorName: string;
  creditorIban: string;
  amount: number;
  currency: string;
  copResult?: 'MATCH' | 'CLOSE_MATCH' | 'NO_MATCH' | null;
  reconciliationStatus: string;
}

export interface BulkBatchResponse {
  batchId: string;
  consentId: string;
  idempotencyKey: string;
  batchReference: string;
  fileFormat: BulkFileFormat;
  declaredFileHash: string;
  auditedFileHash: string;
  status: string;
  approverIds: string[];
  totalAmount: number;
  items: BulkPaymentItemResponse[];
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface BulkBatchListResponse {
  items: BulkBatchResponse[];
  count: number;
}

export type InsuranceSector = 'MOTOR' | 'HEALTH' | 'TRAVEL' | 'LIFE' | 'PROPERTY' | 'MARINE' | 'SME';

export interface InsurancePolicySummary {
  policyId: string;
  consentId: string;
  holderId: string;
  lfiId: string;
  sector: InsuranceSector;
  policyNumber: string;
  status: string;
  premiumDataJwe: string;
  expiresAt: string;
}

export interface InsurancePolicyListResponse {
  items: InsurancePolicySummary[];
  count: number;
}

export interface InsuranceLfiQuote {
  quoteId: string;
  lfiId: string;
  sector: InsuranceSector;
  annualPremium: number;
  currency: string;
  coverageSummary: string;
  premiumDataJwe: string;
  validUntil: string;
}

export interface InsuranceWebhookEvent {
  eventId: string;
  ceId: string;
  ceType: string;
  traceparent: string;
  hmacSignature: string;
  deliveryStatus: string;
  attemptCount: number;
  emittedAt: string;
}

export interface InsuranceQuoteRequestPayload {
  sector: InsuranceSector;
  coverageDetails: string;
  sumInsured: number;
  currency: string;
  lfiIds: string[];
}

export interface InsuranceQuoteRequestResponse {
  quoteRequestId: string;
  consentId: string;
  idempotencyKey: string;
  sector: InsuranceSector;
  coverageDetails: string;
  sumInsured: number;
  currency: string;
  quotes: InsuranceLfiQuote[];
  bestQuoteId: string;
  acceptedQuoteId?: string | null;
  acceptedBy?: string | null;
  issuedPolicyNumber?: string | null;
  status: string;
  webhookEvents: InsuranceWebhookEvent[];
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface InsuranceQuoteRequestListResponse {
  items: InsuranceQuoteRequestResponse[];
  count: number;
}

export interface FxOnboardingPayload {
  corridor: string;
  beneficiaryName: string;
  beneficiaryAccount: string;
  kycTier: string;
}

export interface FxOnboardingResponse {
  onboardingId: string;
  consentId: string;
  corridor: string;
  beneficiaryName: string;
  beneficiaryAccount: string;
  kycTier: string;
  status: string;
  createdAt: string;
}

export interface FxQuotePayload {
  corridor: string;
  sourceCurrency: string;
  targetCurrency: string;
  sourceAmount: number;
}

export interface FxQuoteResponse {
  quoteId: string;
  consentId: string;
  idempotencyKey: string;
  corridor: string;
  sourceCurrency: string;
  targetCurrency: string;
  sourceAmount: number;
  exchangeRate: number;
  targetAmount: number;
  feeAmount: number;
  nebrasSpecVersion: string;
  status: string;
  expiresAt: string;
  createdAt: string;
}

export interface FxExecuteRemittancePayload {
  onboardingId: string;
  quoteId: string;
  purposeCode: string;
}

export interface FxRemittanceResponse {
  remittanceId: string;
  consentId: string;
  idempotencyKey: string;
  onboardingId: string;
  quoteId: string;
  corridor: string;
  sourceCurrency: string;
  targetCurrency: string;
  sourceAmount: number;
  targetAmount: number;
  purposeCode: string;
  hitlRequired: boolean;
  hitlApprovedBy?: string | null;
  nebrasReceiptId?: string | null;
  status: string;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface FxRemittanceListResponse {
  items: FxRemittanceResponse[];
  count: number;
}

export interface WebhookSubscriptionPayload {
  callbackUrl: string;
  eventTypes: string[];
  signingKeyAlias: string;
}

export interface WebhookSubscriptionResponse {
  subscriptionId: string;
  consentId: string;
  idempotencyKey: string;
  callbackUrl: string;
  eventTypes: string[];
  signingKeyAlias: string;
  status: string;
  createdAt: string;
}

export interface WebhookSubscriptionListResponse {
  items: WebhookSubscriptionResponse[];
  count: number;
}

export interface WebhookDeliveryResponse {
  deliveryId: string;
  subscriptionId: string;
  consentId: string;
  ceId: string;
  ceType: string;
  traceparent: string;
  mandateId?: string | null;
  hmacSignature: string;
  status: string;
  attemptCount: number;
  lastHttpStatus: number;
  lastError?: string | null;
  nextRetryAt?: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface WebhookDeliveryListResponse {
  items: WebhookDeliveryResponse[];
  count: number;
}

export interface TrustFrameworkParticipantResponse {
  participantId: string;
  organisationName: string;
  jurisdiction: string;
  directoryId: string;
  roles: string[];
  status: string;
  jwksUri: string;
  registeredAt: string;
  updatedAt: string;
}

export interface TrustFrameworkDirectoryListResponse {
  items: TrustFrameworkParticipantResponse[];
  count: number;
}

export interface DcrRegisterPayload {
  softwareStatement: string;
  clientName: string;
  requestedRoles: string[];
  requestedScopes: string[];
  redirectUris: string[];
}

export interface DcrClientResponse {
  clientId: string;
  participantId: string;
  ssaId: string;
  softwareId: string;
  clientName: string;
  grantedRoles: string[];
  grantedScopes: string[];
  redirectUris: string[];
  jwkThumbprint: string;
  status: string;
  createdAt: string;
}

export interface DcrAuthorizeCheckResponse {
  clientId: string;
  requiredRole: string;
  requiredScope: string;
  authorized: boolean;
}

export interface DashboardSummaryTelemetry {
  totalConsents: number;
  activeConsents: number;
  revokedConsents: number;
  revocationRatePct: number;
  submittedApps: number;
  provisionedApps: number;
  rejectedApps: number;
  activeDcrClients: number;
  totalPayments: number;
  acceptedPayments: number;
  disputeCount: number;
  avgLatencyMs: number;
  p95LatencyMs: number;
  conformanceStatus: string;
  conformanceSpecReleases: string[];
  conformanceJourneys: string[];
  generatedAt: string;
}

export interface DashboardTestHealthSnapshot {
  lastCiResult: string;
  measuredCoveragePct: number;
  unitTestsCount: number;
  integrationTestsCount: number;
  regressionTestsCount: number;
  flakyTests: string[];
  manifest: string;
  recordedAt: string;
}

export interface ConformanceRunPayload {
  specRelease: string;
  mode: string;
  tppOrganisationId: string;
}

export interface ConformanceRunResponse {
  runId: string;
  specRelease: string;
  mode: string;
  tppOrganisationId: string;
  status: string;
  contractPathsVerified: number;
  verifiedJourneys: string[];
  securityProfiles: string[];
  executedAt: string;
}

export interface ConformanceRunListResponse {
  items: ConformanceRunResponse[];
  count: number;
}

export class DashboardApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

function interactionHeader(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `dash-${crypto.randomUUID()}`;
  }
  return `dash-${Date.now()}`;
}

export class DashboardClient {
  private readonly apiBaseUrl: string;
  private readonly accessToken: string;

  constructor(apiBaseUrl: string, accessToken: string) {
    this.apiBaseUrl = apiBaseUrl.replace(/\/$/, '');
    this.accessToken = accessToken;
  }

  async getKpis(): Promise<DashboardKpis> {
    return this.request<DashboardKpis>('/open-finance/v1/dashboard/kpis', { method: 'GET' });
  }

  async listConsents(): Promise<DashboardConsentSummary[]> {
    const res = await this.request<{ items: DashboardConsentSummary[] }>('/open-finance/v1/dashboard/consents', {
      method: 'GET',
    });
    return res.items || [];
  }

  async submitPayment(payload: DashboardPaymentRequest): Promise<DashboardPaymentOutcome> {
    return this.request<DashboardPaymentOutcome>('/open-finance/v1/dashboard/payments', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Idempotency-Key': interactionHeader(),
      },
      body: JSON.stringify(payload),
    });
  }

  async revokeConsent(consentId: string, reason = 'CustomerRevokedViaDashboard'): Promise<DashboardConsentSummary> {
    return this.request<DashboardConsentSummary>(
      `/open-finance/v1/dashboard/consents/${encodeURIComponent(consentId)}/revoke`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ reason }),
      }
    );
  }

  async provisionTpp(payload: OfJ1ProvisionRequest): Promise<OfJ1ProvisionResponse> {
    return this.request<OfJ1ProvisionResponse>('/internal/keycloak/provision', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    });
  }

  async createAisConsent(scope = 'accounts balances transactions', ttlMinutes = 15): Promise<OfJ1ConsentResponse> {
    return this.request<OfJ1ConsentResponse>('/internal/sca/consent', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ scope, ttlMinutes }),
    });
  }

  async authorizeAisConsent(consentId: string): Promise<OfJ1ConsentResponse> {
    return this.request<OfJ1ConsentResponse>(
      `/internal/sca/consent/${encodeURIComponent(consentId)}/authorize`,
      { method: 'POST' }
    );
  }

  async getAispAccounts(consentId: string): Promise<AispAccountsEnvelope> {
    return this.request<AispAccountsEnvelope>('/open-banking/v3.1/aisp/accounts', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async getAispBalances(consentId: string, accountId: string): Promise<AispBalancesEnvelope> {
    return this.request<AispBalancesEnvelope>(
      `/open-banking/v3.1/aisp/accounts/${encodeURIComponent(accountId)}/balances`,
      {
        method: 'GET',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async getAispTransactions(consentId: string, accountId: string): Promise<AispTransactionsEnvelope> {
    return this.request<AispTransactionsEnvelope>(
      `/open-banking/v3.1/aisp/accounts/${encodeURIComponent(accountId)}/transactions`,
      {
        method: 'GET',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async revokeAisConsent(consentId: string): Promise<OfJ1ConsentResponse> {
    return this.request<OfJ1ConsentResponse>(
      `/internal/sca/consent/${encodeURIComponent(consentId)}`,
      { method: 'DELETE' }
    );
  }

  async registerVrpMandate(consentId: string, payload: VrpMandateRequest): Promise<VrpMandateResponse> {
    return this.request<VrpMandateResponse>('/open-banking/v3.1/vrp/mandates', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
      },
      body: JSON.stringify(payload),
    });
  }

  async getVrpMandate(consentId: string): Promise<VrpMandateResponse> {
    return this.request<VrpMandateResponse>('/open-banking/v3.1/vrp/mandates', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async submitVrpPayment(
    consentId: string,
    payload: VrpBillPaymentRequest,
    idempotencyKey = interactionHeader()
  ): Promise<VrpBillPaymentResponse> {
    return this.request<VrpBillPaymentResponse>('/open-banking/v3.1/vrp/payments', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async listVrpPayments(consentId: string): Promise<VrpPaymentListResponse> {
    return this.request<VrpPaymentListResponse>('/open-banking/v3.1/vrp/payments', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async approveVrpHitl(paymentId: string, operatorId: string): Promise<VrpBillPaymentResponse> {
    return this.request<VrpBillPaymentResponse>(
      `/internal/sca/vrp/payments/${encodeURIComponent(paymentId)}/hitl-approve`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ operatorId }),
      }
    );
  }

  async refundVrpPayment(consentId: string, paymentId: string): Promise<VrpBillPaymentResponse> {
    return this.request<VrpBillPaymentResponse>(
      `/open-banking/v3.1/vrp/payments/${encodeURIComponent(paymentId)}/refund`,
      {
        method: 'POST',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async disputeVrpPayment(
    consentId: string,
    paymentId: string,
    reason: string
  ): Promise<VrpBillPaymentResponse> {
    return this.request<VrpBillPaymentResponse>(
      `/open-banking/v3.1/vrp/payments/${encodeURIComponent(paymentId)}/dispute`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-Consent-ID': consentId,
        },
        body: JSON.stringify({ reason }),
      }
    );
  }

  async prepareBulkBatch(
    consentId: string,
    payload: PrepareBulkBatchRequest,
    idempotencyKey = interactionHeader()
  ): Promise<BulkBatchResponse> {
    return this.request<BulkBatchResponse>('/open-banking/v3.1/bulk/batches', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async runBulkCopCheck(consentId: string, batchId: string): Promise<BulkBatchResponse> {
    return this.request<BulkBatchResponse>(
      `/open-banking/v3.1/bulk/batches/${encodeURIComponent(batchId)}/cop-check`,
      {
        method: 'POST',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async approveBulkBatch(batchId: string): Promise<BulkBatchResponse> {
    return this.request<BulkBatchResponse>(
      `/internal/sca/bulk/batches/${encodeURIComponent(batchId)}/approvals`,
      {
        method: 'POST',
      }
    );
  }

  async executeBulkBatch(consentId: string, batchId: string): Promise<BulkBatchResponse> {
    return this.request<BulkBatchResponse>(
      `/open-banking/v3.1/bulk/batches/${encodeURIComponent(batchId)}/execute`,
      {
        method: 'POST',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async getBulkReconciliation(consentId: string, batchId: string): Promise<BulkBatchResponse> {
    return this.request<BulkBatchResponse>(
      `/open-banking/v3.1/bulk/batches/${encodeURIComponent(batchId)}/reconciliation`,
      {
        method: 'GET',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async listBulkBatches(consentId: string): Promise<BulkBatchListResponse> {
    return this.request<BulkBatchListResponse>('/open-banking/v3.1/bulk/batches', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async listInsurancePolicies(consentId: string): Promise<InsurancePolicyListResponse> {
    return this.request<InsurancePolicyListResponse>('/open-banking/v3.1/insurance/policies', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async requestInsuranceQuotes(
    consentId: string,
    payload: InsuranceQuoteRequestPayload,
    idempotencyKey = interactionHeader()
  ): Promise<InsuranceQuoteRequestResponse> {
    return this.request<InsuranceQuoteRequestResponse>('/open-banking/v3.1/insurance/quotes', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async getInsuranceQuoteRequest(
    consentId: string,
    quoteRequestId: string
  ): Promise<InsuranceQuoteRequestResponse> {
    return this.request<InsuranceQuoteRequestResponse>(
      `/open-banking/v3.1/insurance/quotes/${encodeURIComponent(quoteRequestId)}`,
      {
        method: 'GET',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async listInsuranceQuoteRequests(consentId: string): Promise<InsuranceQuoteRequestListResponse> {
    return this.request<InsuranceQuoteRequestListResponse>('/open-banking/v3.1/insurance/quotes', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async acceptInsuranceQuote(
    quoteRequestId: string,
    quoteId: string
  ): Promise<InsuranceQuoteRequestResponse> {
    return this.request<InsuranceQuoteRequestResponse>(
      `/internal/sca/insurance/quotes/${encodeURIComponent(quoteRequestId)}/accept`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ quoteId }),
      }
    );
  }

  async recordInsuranceIssuanceWebhook(
    eventId: string,
    quoteRequestId: string,
    issuedPolicyNumber: string
  ): Promise<InsuranceQuoteRequestResponse> {
    return this.request<InsuranceQuoteRequestResponse>('/internal/sca/insurance/webhooks/issuance', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ eventId, quoteRequestId, issuedPolicyNumber }),
    });
  }

  async onboardFxBeneficiary(
    consentId: string,
    payload: FxOnboardingPayload
  ): Promise<FxOnboardingResponse> {
    return this.request<FxOnboardingResponse>('/open-banking/v3.1/fx/onboarding', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
      },
      body: JSON.stringify(payload),
    });
  }

  async requestFxQuote(
    consentId: string,
    payload: FxQuotePayload,
    idempotencyKey = interactionHeader()
  ): Promise<FxQuoteResponse> {
    return this.request<FxQuoteResponse>('/open-banking/v3.1/fx/quotes', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async executeFxRemittance(
    consentId: string,
    payload: FxExecuteRemittancePayload,
    idempotencyKey = interactionHeader()
  ): Promise<FxRemittanceResponse> {
    return this.request<FxRemittanceResponse>('/open-banking/v3.1/fx/remittances', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async getFxRemittance(consentId: string, remittanceId: string): Promise<FxRemittanceResponse> {
    return this.request<FxRemittanceResponse>(
      `/open-banking/v3.1/fx/remittances/${encodeURIComponent(remittanceId)}`,
      {
        method: 'GET',
        headers: { 'X-Consent-ID': consentId },
      }
    );
  }

  async listFxRemittances(consentId: string): Promise<FxRemittanceListResponse> {
    return this.request<FxRemittanceListResponse>('/open-banking/v3.1/fx/remittances', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async approveFxRemittanceHitl(remittanceId: string): Promise<FxRemittanceResponse> {
    return this.request<FxRemittanceResponse>(
      `/internal/sca/fx/remittances/${encodeURIComponent(remittanceId)}/hitl-approve`,
      {
        method: 'POST',
      }
    );
  }

  async registerWebhookSubscription(
    consentId: string,
    payload: WebhookSubscriptionPayload,
    idempotencyKey = interactionHeader()
  ): Promise<WebhookSubscriptionResponse> {
    return this.request<WebhookSubscriptionResponse>('/open-banking/v3.1/webhooks/subscriptions', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Consent-ID': consentId,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async listWebhookSubscriptions(consentId: string): Promise<WebhookSubscriptionListResponse> {
    return this.request<WebhookSubscriptionListResponse>('/open-banking/v3.1/webhooks/subscriptions', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async listWebhookDeliveries(consentId: string): Promise<WebhookDeliveryListResponse> {
    return this.request<WebhookDeliveryListResponse>('/open-banking/v3.1/webhooks/deliveries', {
      method: 'GET',
      headers: { 'X-Consent-ID': consentId },
    });
  }

  async retryWebhookDelivery(deliveryId: string): Promise<WebhookDeliveryResponse> {
    return this.request<WebhookDeliveryResponse>(
      `/internal/sca/webhooks/deliveries/${encodeURIComponent(deliveryId)}/retry`,
      {
        method: 'POST',
      }
    );
  }

  async listTrustFrameworkDirectory(): Promise<TrustFrameworkDirectoryListResponse> {
    return this.request<TrustFrameworkDirectoryListResponse>('/souq/trust-framework/directory', {
      method: 'GET',
    });
  }

  async registerDcrClient(
    payload: DcrRegisterPayload,
    idempotencyKey = interactionHeader()
  ): Promise<DcrClientResponse> {
    return this.request<DcrClientResponse>('/souq/trust-framework/dcr/register', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async checkDcrRoleAccess(
    clientId: string,
    requiredRole: string,
    requiredScope: string
  ): Promise<DcrAuthorizeCheckResponse> {
    return this.request<DcrAuthorizeCheckResponse>(
      `/souq/trust-framework/dcr/${encodeURIComponent(clientId)}/authorize-check`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({ requiredRole, requiredScope }),
      }
    );
  }

  async getDashboardSummary(): Promise<DashboardSummaryTelemetry> {
    return this.request<DashboardSummaryTelemetry>('/portal/sandbox/dashboard/summary', {
      method: 'GET',
    });
  }

  async getDashboardTestHealth(): Promise<DashboardTestHealthSnapshot> {
    return this.request<DashboardTestHealthSnapshot>('/portal/sandbox/test-health', {
      method: 'GET',
    });
  }

  async runConformanceRelease(
    payload: ConformanceRunPayload,
    idempotencyKey = interactionHeader()
  ): Promise<ConformanceRunResponse> {
    return this.request<ConformanceRunResponse>('/portal/sandbox/conformance/run', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
  }

  async listConformanceRuns(): Promise<ConformanceRunListResponse> {
    return this.request<ConformanceRunListResponse>('/portal/sandbox/conformance/runs', {
      method: 'GET',
    });
  }

  private async request<T>(path: string, init: RequestInit): Promise<T> {
    const headers = new Headers(init.headers);
    headers.set('Authorization', `Bearer ${this.accessToken}`);
    headers.set('X-FAPI-Interaction-ID', interactionHeader());

    const resp = await fetch(`${this.apiBaseUrl}${path}`, {
      ...init,
      headers,
      cache: 'no-store',
    });

    const text = await resp.text();
    const parsed = text ? (JSON.parse(text) as Record<string, unknown>) : {};
    if (!resp.ok) {
      const code = String(parsed.code || `http_${resp.status}`);
      const msg = String(parsed.message || `Request failed (${resp.status})`);
      throw new DashboardApiError(resp.status, code, msg);
    }
    return parsed as T;
  }
}
