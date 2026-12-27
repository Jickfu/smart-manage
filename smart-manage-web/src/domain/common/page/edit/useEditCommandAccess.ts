import { useLayoutEffect, useRef } from 'react';
import type { AccessResource } from '../access/access';
import { usePermissionAccess } from '../access/usePermissionAccess';

/** 按钮过滤只处理显示，异步校验结束时还需核对当前命令本身的授权和页面存活状态。 */
export function useEditCommandAccess(
  access: AccessResource<{ save: string; submit?: string }> | undefined,
  blocked: boolean,
  hasSave: boolean,
  hasSubmit = false,
) {
  const { can } = usePermissionAccess(access?.prefix);
  const save = hasSave && can(access?.permissions.save);
  const submit = hasSubmit && can(access?.permissions.submit);
  const allowed = useRef({ save: false, submit: false });
  useLayoutEffect(() => {
    allowed.current = { save: save && !blocked, submit: submit && !blocked };
    return () => {
      allowed.current = { save: false, submit: false };
    };
  }, [blocked, save, submit]);
  return {
    editable: (!hasSave && !hasSubmit) || save || submit,
    canExecute: (command: 'save' | 'submit') => allowed.current[command],
  };
}
