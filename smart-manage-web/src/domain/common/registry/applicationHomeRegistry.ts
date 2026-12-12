import type { ComponentType } from 'react';

export interface ApplicationHomeRegistration {
  appNumber: string;
  component: ComponentType<{ active: boolean }>;
}
