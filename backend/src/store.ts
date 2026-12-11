import type { OrgPolicy } from './schema.js';

export interface Entitlement {
  plan: 'plus';
  productId: string;
  expiresAt: string;
}

export interface Org {
  id: string;
  name: string;
  joinCode: string;
  adminKeyHash: string;
  policy: OrgPolicy;
  createdAt: string;
}

/**
 * Server state. It holds counters, entitlements, revocations and organization settings keyed by
 * anonymous ids, never message content. Organization statistics are aggregate counts only.
 * MemoryStore suits a single instance; run more than one only with a shared implementation (for
 * example Redis or Postgres) behind this interface.
 */
export interface Store {
  isRevoked(installId: string): Promise<boolean>;
  incrementUsage(installId: string, day: string): Promise<number>;
  decrementUsage(installId: string, day: string): Promise<void>;
  getUsage(installId: string, day: string): Promise<number>;
  getEntitlement(installId: string): Promise<Entitlement | null>;
  setEntitlement(installId: string, entitlement: Entitlement): Promise<void>;
  /** Links a purchase to an install, moving it from any previous install (restore on a new device). */
  linkPurchase(purchaseKey: string, installId: string): Promise<void>;
  /** Removes everything held for the install and revokes its token. */
  deleteInstall(installId: string): Promise<void>;

  createOrg(org: Org): Promise<void>;
  getOrg(orgId: string): Promise<Org | null>;
  findOrgByJoinCode(code: string): Promise<Org | null>;
  updateOrg(org: Org): Promise<void>;
  setMembership(installId: string, orgId: string | null): Promise<void>;
  getMembership(installId: string): Promise<string | null>;
  countMembers(orgId: string): Promise<number>;
  /** Aggregate action count per organization and day. Never per member. */
  recordOrgAction(orgId: string, day: string): Promise<void>;
  orgActions(orgId: string, days: string[]): Promise<Array<{ day: string; actions: number }>>;

  /** Theme installs are counted once per install; only totals are ever reported. */
  recordThemeInstall(themeId: string, installId: string): Promise<void>;
  hasThemeInstall(themeId: string, installId: string): Promise<boolean>;
  themeInstallCount(themeId: string): Promise<number>;
  /** One rating (1–5) per install and theme; a new rating replaces the old one. */
  setThemeRating(themeId: string, installId: string, stars: number): Promise<void>;
  themeRating(themeId: string): Promise<{ average: number; count: number }>;
}

export class MemoryStore implements Store {
  private readonly usage = new Map<string, number>();
  private readonly entitlements = new Map<string, Entitlement>();
  private readonly purchases = new Map<string, string>();
  private readonly revoked = new Set<string>();
  private readonly orgs = new Map<string, Org>();
  private readonly memberships = new Map<string, string>();
  private readonly themeInstalls = new Map<string, Set<string>>();
  private readonly themeRatings = new Map<string, Map<string, number>>();
  private readonly orgDaily = new Map<string, number>();

  async isRevoked(installId: string): Promise<boolean> {
    return this.revoked.has(installId);
  }

  async incrementUsage(installId: string, day: string): Promise<number> {
    this.pruneOldDays(day);
    const key = `${day}:${installId}`;
    const value = (this.usage.get(key) ?? 0) + 1;
    this.usage.set(key, value);
    return value;
  }

  async decrementUsage(installId: string, day: string): Promise<void> {
    const key = `${day}:${installId}`;
    const value = (this.usage.get(key) ?? 0) - 1;
    if (value <= 0) this.usage.delete(key);
    else this.usage.set(key, value);
  }

  async getUsage(installId: string, day: string): Promise<number> {
    return this.usage.get(`${day}:${installId}`) ?? 0;
  }

  async getEntitlement(installId: string): Promise<Entitlement | null> {
    return this.entitlements.get(installId) ?? null;
  }

  async setEntitlement(installId: string, entitlement: Entitlement): Promise<void> {
    this.entitlements.set(installId, entitlement);
  }

  async linkPurchase(purchaseKey: string, installId: string): Promise<void> {
    const previous = this.purchases.get(purchaseKey);
    if (previous && previous !== installId) this.entitlements.delete(previous);
    this.purchases.set(purchaseKey, installId);
  }

  async deleteInstall(installId: string): Promise<void> {
    for (const key of [...this.usage.keys()]) if (key.endsWith(`:${installId}`)) this.usage.delete(key);
    this.entitlements.delete(installId);
    for (const [purchase, owner] of [...this.purchases.entries()]) if (owner === installId) this.purchases.delete(purchase);
    this.memberships.delete(installId);
    for (const installs of this.themeInstalls.values()) installs.delete(installId);
    for (const ratings of this.themeRatings.values()) ratings.delete(installId);
    this.revoked.add(installId);
  }

  async recordThemeInstall(themeId: string, installId: string): Promise<void> {
    const installs = this.themeInstalls.get(themeId) ?? new Set<string>();
    installs.add(installId);
    this.themeInstalls.set(themeId, installs);
  }

  async hasThemeInstall(themeId: string, installId: string): Promise<boolean> {
    return this.themeInstalls.get(themeId)?.has(installId) ?? false;
  }

  async themeInstallCount(themeId: string): Promise<number> {
    return this.themeInstalls.get(themeId)?.size ?? 0;
  }

  async setThemeRating(themeId: string, installId: string, stars: number): Promise<void> {
    const ratings = this.themeRatings.get(themeId) ?? new Map<string, number>();
    ratings.set(installId, stars);
    this.themeRatings.set(themeId, ratings);
  }

  async themeRating(themeId: string): Promise<{ average: number; count: number }> {
    const values = [...(this.themeRatings.get(themeId)?.values() ?? [])];
    if (values.length === 0) return { average: 0, count: 0 };
    return { average: values.reduce((a, b) => a + b, 0) / values.length, count: values.length };
  }

  async createOrg(org: Org): Promise<void> {
    this.orgs.set(org.id, org);
  }

  async getOrg(orgId: string): Promise<Org | null> {
    return this.orgs.get(orgId) ?? null;
  }

  async findOrgByJoinCode(code: string): Promise<Org | null> {
    for (const org of this.orgs.values()) if (org.joinCode === code) return org;
    return null;
  }

  async updateOrg(org: Org): Promise<void> {
    this.orgs.set(org.id, org);
  }

  async setMembership(installId: string, orgId: string | null): Promise<void> {
    if (orgId) this.memberships.set(installId, orgId);
    else this.memberships.delete(installId);
  }

  async getMembership(installId: string): Promise<string | null> {
    return this.memberships.get(installId) ?? null;
  }

  async countMembers(orgId: string): Promise<number> {
    let count = 0;
    for (const value of this.memberships.values()) if (value === orgId) count++;
    return count;
  }

  async recordOrgAction(orgId: string, day: string): Promise<void> {
    const key = `${orgId}:${day}`;
    this.orgDaily.set(key, (this.orgDaily.get(key) ?? 0) + 1);
  }

  async orgActions(orgId: string, days: string[]): Promise<Array<{ day: string; actions: number }>> {
    return days.map((day) => ({ day, actions: this.orgDaily.get(`${orgId}:${day}`) ?? 0 }));
  }

  private lastPrunedDay = '';

  private pruneOldDays(today: string): void {
    if (this.lastPrunedDay === today) return;
    this.lastPrunedDay = today;
    for (const key of [...this.usage.keys()]) if (!key.startsWith(`${today}:`)) this.usage.delete(key);
  }
}
