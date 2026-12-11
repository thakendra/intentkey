import { createHmac, randomUUID, timingSafeEqual } from 'node:crypto';

/**
 * Anonymous install tokens: `<installId>.<HMAC(installId)>`. No account, email or device
 * identifier is involved; the id only scopes quotas, entitlements and deletion.
 */
export function issueInstallToken(secret: string): { installId: string; token: string } {
  const installId = randomUUID();
  return { installId, token: `${installId}.${sign(secret, installId)}` };
}

export function verifyInstallToken(secret: string, token: string): string | null {
  const dot = token.lastIndexOf('.');
  if (dot <= 0) return null;
  const installId = token.slice(0, dot);
  const signature = Buffer.from(token.slice(dot + 1), 'base64url');
  const expected = Buffer.from(sign(secret, installId), 'base64url');
  if (signature.length !== expected.length || !timingSafeEqual(signature, expected)) return null;
  return installId;
}

function sign(secret: string, installId: string): string {
  return createHmac('sha256', secret).update(installId).digest('base64url');
}
