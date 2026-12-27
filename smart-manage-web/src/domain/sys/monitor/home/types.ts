export interface MonitorOverview {
  hostTelemetryAvailable: number;
  hostTotal: number;
  applicationOnline: number;
  applicationTotal: number;
  observerInstanceId?: string;
  sampledAt?: string;
  databaseHealth: string;
  redisHealth: string;
  pendingCount: number;
  firingCount: number;
  criticalCount: number;
  currentAbnormal: Array<{
    id: string;
    ruleName: string;
    status: string;
    startedAt: string;
    severity: string;
    ruleCode: string;
    scopeType: string;
    scopeId: string;
    summary: string;
  }>;
  topology: Array<{
    hostId: string;
    hostName: string;
    telemetryStatus: string;
    onlineInstances: number;
    totalInstances: number;
  }>;
}
