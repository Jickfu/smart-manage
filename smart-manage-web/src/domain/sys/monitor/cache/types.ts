export interface ManagedCache {
  name: string;
  displayName: string;
  type: 'LOCAL' | 'REMOTE';
  description: string;
  expireSeconds: number;
  estimatedSize?: number;
  statisticsAvailable: boolean;
  currentNodeOnly: boolean;
  state: 'NOT_CREATED' | 'UNAVAILABLE' | 'IDLE' | 'ACTIVE';
  statStartedAt?: string;
  statEndedAt?: string;
  getCount: number;
  hitCount: number;
  missCount: number;
  failCount: number;
  hitRate: number;
  qps: number;
  averageGetTime: number;
}

export interface CacheEntry {
  identity: string;
  storage: 'LOCAL' | 'REDIS';
  cacheName?: string;
  cacheDisplayName: string;
  key: string;
  type: string;
  ttl?: string | null;
  memoryBytes?: string | null;
  valueReadable: boolean;
  currentNodeOnly: boolean;
}

export interface CacheEntryKey {
  storage: 'LOCAL' | 'REDIS';
  cacheName?: string;
  key: string;
}

export interface CacheOverview {
  instanceId: string;
  caches: ManagedCache[];
  collectedAt: string;
}

export interface CacheScope {
  type: 'APPLICATION' | 'CACHE' | 'INFRASTRUCTURE';
  name: string;
  resourceKey?: string;
  description?: string;
  expireSeconds?: number;
  valueReadable?: boolean;
  lookupType?: 'USER_ID' | 'CATEGORY_NUMBER' | 'FIXED' | 'INDEX' | 'CATEGORY_ONLY';
  children: CacheScope[];
}

export interface CacheScopeFilter {
  scopeType: 'ALL' | 'APPLICATION' | 'CACHE' | 'INFRASTRUCTURE';
  resourceKey?: string;
  /** 仅完整业务标识查询传入，用户 ID 不经 JS 数值转换。 */
  logicalKey?: string;
}

export interface CacheRuntime {
  available: boolean;
  version: string;
  uptimeSeconds: number;
  usedMemoryBytes: number;
  usedMemoryDisplay: string;
  maxMemoryBytes: number;
  connectedClients: number;
  dbSize: number;
  keyspaceHits: number;
  keyspaceMisses: number;
  hitRate?: number | null;
  database: number;
  collectedAt: string;
}

export interface CacheValueItem {
  name?: string;
  value?: string;
  score?: number;
  base64: boolean;
}

export interface CacheValue {
  key: string;
  type: string;
  truncated: boolean;
  items: CacheValueItem[];
}
