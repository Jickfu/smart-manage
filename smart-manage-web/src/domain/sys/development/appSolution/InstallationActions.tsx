import { Button } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useMenuNavigation } from '@/services/useMenuNavigation';
import { fetchApps } from '../../base/app/api';
import { appQueryKeys } from '../../base/app/queryKeys';
import { useEnterApplication } from '../appWorkspace/useEnterApplication';
import { useWorkspaceEntryAccess } from '../appWorkspace/useWorkspaceEntryAccess';
import type { Installed, Run } from './types';

type InstallationActionsProps = {
  appNumber: string;
  data: Run | Installed;
  onNavigate?: () => void;
};

export function InstallationActions(props: InstallationActionsProps) {
  if ('status' in props.data && props.data.status === 'FAILED') return null;
  const identity = 'requestId' in props.data ? props.data.requestId : props.data.digest;
  return <ApplicationEntries key={identity} {...props} />;
}

/** 执行记录是历史快照，后续入口按当前的工作台权限和可访问应用重新判断。 */
function ApplicationEntries({ appNumber, data, onNavigate }: InstallationActionsProps) {
  const { application } = data;
  const workspace = useMenuNavigation(appNumber)('app_workspace', componentKeys.appWorkspace);
  const { readiness } = useWorkspaceEntryAccess(!!workspace);
  const enter = useEnterApplication();
  const navigation = useCommandMutation({
    mutationFn: enter,
    gcTime: 0,
    networkMode: 'always',
  });
  const apps = useQuery({
    queryKey: appQueryKeys.domainApps(),
    queryFn: fetchApps,
  });
  const target =
    apps.isSuccess && !apps.isFetching
      ? apps.data
          .flatMap((domain) => domain.appList)
          .find((item) => item.domainNumber + '.' + item.number === application)
      : undefined;
  if (!readiness && !target) return null;
  return (
    <>
      {workspace && readiness && (
        <Button
          type={target ? 'default' : 'primary'}
          disabled={navigation.isPending}
          onClick={() => {
            if (workspace({ intent: 'readiness', application })) onNavigate?.();
          }}
        >
          投用检查
        </Button>
      )}
      {target && (
        <Button
          type="primary"
          loading={navigation.isPending}
          onClick={() => {
            // 只让当前回执的订阅者收尾。关窗或更换回执后，旧导航完成不能关闭新候选。
            navigation.mutate(target.number, {
              onSuccess: (opened) => {
                if (opened) onNavigate?.();
              },
            });
          }}
        >
          进入应用
        </Button>
      )}
    </>
  );
}
