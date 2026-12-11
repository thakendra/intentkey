import { createSign } from 'node:crypto';
import { readFileSync } from 'node:fs';

export interface SubscriptionStatus {
  active: boolean;
  productId: string | null;
  expiresAt: string | null;
}

export interface PurchaseVerifier {
  verifySubscription(productId: string, purchaseToken: string): Promise<SubscriptionStatus>;
}

interface ServiceAccount {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

const ACTIVE_STATES = new Set(['SUBSCRIPTION_STATE_ACTIVE', 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD']);

/**
 * Verifies Google Play subscriptions with the Play Developer API (purchases.subscriptionsv2),
 * authenticating as a service account with the androidpublisher scope.
 */
export class GooglePlayVerifier implements PurchaseVerifier {
  private readonly account: ServiceAccount;
  private cachedToken: { value: string; expiresAt: number } | null = null;

  constructor(
    private readonly packageName: string,
    serviceAccountJson: string,
    private readonly fetchImpl: typeof fetch = fetch,
  ) {
    const raw = serviceAccountJson.trim().startsWith('{') ? serviceAccountJson : readFileSync(serviceAccountJson, 'utf8');
    this.account = JSON.parse(raw) as ServiceAccount;
  }

  async verifySubscription(productId: string, purchaseToken: string): Promise<SubscriptionStatus> {
    const url =
      `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
      `${encodeURIComponent(this.packageName)}/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;
    const response = await this.fetchImpl(url, {
      headers: { authorization: `Bearer ${await this.accessToken()}` },
      signal: AbortSignal.timeout(10_000),
    });
    if (response.status === 404 || response.status === 410) return { active: false, productId: null, expiresAt: null };
    if (!response.ok) throw new Error(`Play API returned ${response.status}`);
    const body = (await response.json()) as {
      subscriptionState?: string;
      lineItems?: Array<{ productId?: string; expiryTime?: string }>;
    };
    const item = body.lineItems?.find((line) => line.productId === productId);
    return {
      active: ACTIVE_STATES.has(body.subscriptionState ?? '') && item !== undefined,
      productId: item?.productId ?? null,
      expiresAt: item?.expiryTime ?? null,
    };
  }

  private async accessToken(): Promise<string> {
    const now = Date.now();
    if (this.cachedToken && this.cachedToken.expiresAt - 60_000 > now) return this.cachedToken.value;
    const tokenUri = this.account.token_uri ?? 'https://oauth2.googleapis.com/token';
    const issuedAt = Math.floor(now / 1000);
    const header = base64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
    const claims = base64url(
      JSON.stringify({
        iss: this.account.client_email,
        scope: 'https://www.googleapis.com/auth/androidpublisher',
        aud: tokenUri,
        iat: issuedAt,
        exp: issuedAt + 3600,
      }),
    );
    const signer = createSign('RSA-SHA256');
    signer.update(`${header}.${claims}`);
    const assertion = `${header}.${claims}.${signer.sign(this.account.private_key).toString('base64url')}`;
    const response = await this.fetchImpl(tokenUri, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }),
      signal: AbortSignal.timeout(10_000),
    });
    if (!response.ok) throw new Error(`OAuth token exchange returned ${response.status}`);
    const body = (await response.json()) as { access_token: string; expires_in: number };
    this.cachedToken = { value: body.access_token, expiresAt: now + body.expires_in * 1000 };
    return body.access_token;
  }
}

function base64url(value: string): string {
  return Buffer.from(value).toString('base64url');
}
