import { createCipheriv, createDecipheriv, createECDH, createHash, hkdfSync, randomBytes } from 'node:crypto';
import { z } from 'zod';

/**
 * Zero-Trace sealing ("IKSEAL1"), server side. Mirrors ai.intentkey.core.zerotrace.SealedEnvelope:
 * ECDH P-256 with a per-request client key, HKDF-SHA256 (salt = client public key,
 * info = "intentkey-zero-trace-v1", 64 bytes → request key ‖ response key), AES-256-GCM.
 */
const INFO = Buffer.from('intentkey-zero-trace-v1');
const REQUEST_AAD = Buffer.from('intentkey-zt-req');
const RESPONSE_AAD = Buffer.from('intentkey-zt-res');

export const SealedRequestSchema = z.object({
  v: z.literal(1),
  keyId: z.string(),
  epk: z.string(),
  iv: z.string(),
  ct: z.string(),
});
export type SealedRequest = z.infer<typeof SealedRequestSchema>;

export class ZeroTraceKey {
  readonly keyId: string;
  readonly publicKey: string;
  private readonly ecdh = createECDH('prime256v1');

  /** [privateKeyHex] comes from ZERO_TRACE_PRIVATE_KEY; without it a key is generated per process. */
  constructor(privateKeyHex?: string) {
    if (privateKeyHex) this.ecdh.setPrivateKey(Buffer.from(privateKeyHex, 'hex'));
    else this.ecdh.generateKeys();
    const pub = this.ecdh.getPublicKey();
    this.publicKey = pub.toString('base64url');
    this.keyId = createHash('sha256').update(pub).digest('base64url').slice(0, 16);
  }

  /** Decrypts a sealed request. Throws on a wrong key id or a tampered payload. */
  open(request: SealedRequest): { plaintext: Buffer; responseKey: Buffer } {
    if (request.keyId !== this.keyId) throw new Error('unknown key');
    const epk = Buffer.from(request.epk, 'base64url');
    const shared = this.ecdh.computeSecret(epk);
    const okm = Buffer.from(hkdfSync('sha256', shared, epk, INFO, 64));
    const plaintext = aesOpen(okm.subarray(0, 32), Buffer.from(request.iv, 'base64url'), REQUEST_AAD, Buffer.from(request.ct, 'base64url'));
    return { plaintext, responseKey: okm.subarray(32, 64) };
  }

  static sealResponse(responseKey: Buffer, plaintext: Buffer, iv: Buffer = randomBytes(12)): { iv: string; ct: string } {
    const cipher = createCipheriv('aes-256-gcm', responseKey, iv);
    cipher.setAAD(RESPONSE_AAD);
    const ct = Buffer.concat([cipher.update(plaintext), cipher.final(), cipher.getAuthTag()]);
    return { iv: iv.toString('base64url'), ct: ct.toString('base64url') };
  }

  /** Client-side sealing, used by tests and the test-vector generator. */
  static sealRequest(serverPublicKey: string, keyId: string, plaintext: Buffer, ephemeralPrivateHex?: string, iv: Buffer = randomBytes(12)) {
    const client = createECDH('prime256v1');
    if (ephemeralPrivateHex) client.setPrivateKey(Buffer.from(ephemeralPrivateHex, 'hex'));
    else client.generateKeys();
    const epk = client.getPublicKey();
    const shared = client.computeSecret(Buffer.from(serverPublicKey, 'base64url'));
    const okm = Buffer.from(hkdfSync('sha256', shared, epk, INFO, 64));
    const cipher = createCipheriv('aes-256-gcm', okm.subarray(0, 32), iv);
    cipher.setAAD(REQUEST_AAD);
    const ct = Buffer.concat([cipher.update(plaintext), cipher.final(), cipher.getAuthTag()]);
    return {
      request: { v: 1 as const, keyId, epk: epk.toString('base64url'), iv: iv.toString('base64url'), ct: ct.toString('base64url') },
      responseKey: okm.subarray(32, 64),
    };
  }
}

function aesOpen(key: Buffer, iv: Buffer, aad: Buffer, data: Buffer): Buffer {
  const decipher = createDecipheriv('aes-256-gcm', key, iv);
  decipher.setAAD(aad);
  decipher.setAuthTag(data.subarray(data.length - 16));
  return Buffer.concat([decipher.update(data.subarray(0, data.length - 16)), decipher.final()]);
}

export function openSealedResponse(responseKey: Buffer, response: { iv: string; ct: string }): Buffer {
  return aesOpen(responseKey, Buffer.from(response.iv, 'base64url'), RESPONSE_AAD, Buffer.from(response.ct, 'base64url'));
}
