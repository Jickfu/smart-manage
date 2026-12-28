import { createContext, type Dispatch, type SetStateAction } from 'react';

type ClosedGroups = Record<string, string[]>;

export const PanelSession = createContext<
  [ClosedGroups, Dispatch<SetStateAction<ClosedGroups>>] | null
>(null);
