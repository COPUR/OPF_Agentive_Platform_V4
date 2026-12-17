import {
  DashboardClient,
  type WebhookDeliveryResponse,
  type WebhookSubscriptionResponse,
} from './dashboardClient.ts';

export interface WebhookSubscriptionInput {
  consentId: string;
  callbackUrl: string;
  eventTypes: string[];
  signingKeyAlias: string;
  idempotencyKey?: string;
}

function requireAuthContext(apiBaseUrl: string, accessToken: string): DashboardClient {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before running OF-21 webhook operations.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for authenticated OF-21 webhook calls.');
  }
  return new DashboardClient(apiBaseUrl, accessToken);
}

export async function executeOf21RegisterSubscription(
  apiBaseUrl: string,
  accessToken: string,
  input: WebhookSubscriptionInput
): Promise<WebhookSubscriptionResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!input.consentId.trim() || !input.callbackUrl.trim() || input.eventTypes.length === 0) {
    throw new Error('Consent ID, HTTPS callback URL, and at least one event type are required.');
  }
  if (!input.callbackUrl.trim().toLowerCase().startsWith('https://')) {
    throw new Error('Webhook callbackUrl must use https://.');
  }
  return client.registerWebhookSubscription(
    input.consentId.trim(),
    {
      callbackUrl: input.callbackUrl.trim(),
      eventTypes: input.eventTypes.map((e) => e.trim()),
      signingKeyAlias: (input.signingKeyAlias || 'tpp-hmac-v1').trim(),
    },
    input.idempotencyKey
  );
}

export async function executeOf21RetryDelivery(
  apiBaseUrl: string,
  accessToken: string,
  deliveryId: string
): Promise<WebhookDeliveryResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!deliveryId.trim()) {
    throw new Error('deliveryId is required to retry webhook delivery.');
  }
  return client.retryWebhookDelivery(deliveryId.trim());
}
