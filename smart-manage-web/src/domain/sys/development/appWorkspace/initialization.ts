export interface Dataset {
  objectKey: string;
  name: string;
  publishedVersion: number;
  global: boolean;
  automatic: boolean;
  populated: boolean;
  dependencies: string[];
}

export interface InitializationPlan {
  orgId: string;
  enabled: boolean;
  datasets: Dataset[];
}
