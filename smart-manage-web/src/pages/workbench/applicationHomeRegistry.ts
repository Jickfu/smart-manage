import { createElement } from 'react';
import type { ApplicationHomeRegistration } from '@/domain/common/registry/applicationHomeRegistry';
import { applicationHomes } from '@/domain/common/registry/applicationHomes.gen';

const homes = new Map<string, ApplicationHomeRegistration['component']>();
for (const registration of applicationHomes) {
  if (homes.has(registration.appNumber)) throw new Error(`重复应用首页：${registration.appNumber}`);
  homes.set(registration.appNumber, registration.component);
}

export function resolveApplicationHome(appNumber: string, active: boolean) {
  const component = homes.get(appNumber);
  return component ? createElement(component, { active }) : null;
}
