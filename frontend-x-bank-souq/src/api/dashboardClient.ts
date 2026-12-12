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
