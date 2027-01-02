import { useEffect, useEffectEvent, type RefObject } from 'react';

export type WorkspaceLocation = {
  revision?: string;
  target?: string;
  handledRef: RefObject<string | undefined>;
};

/** 页签显式定位只响应一次。调用方在页签级保留修订号，内部视图重建不再重复定位。 */
export function useWorkspaceLocation(request: WorkspaceLocation, select: (target: string) => void) {
  const { revision, target, handledRef } = request;
  const locate = useEffectEvent(select);
  useEffect(() => {
    if (!target || !revision || revision === handledRef.current) return;
    handledRef.current = revision;
    locate(target);
  }, [handledRef, revision, target]);
}
