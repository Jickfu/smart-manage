import { Button } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import WorkspaceReportEditor from '../appWorkspace/report/WorkspaceReportEditor';
import { useWorkspaceAccess } from '../appWorkspace/useWorkspaceAccess';
import PrintTemplates from '../billPrint/PrintTemplates';
import { billApplication } from './members';
import { canInspect } from './conflictAccess';
import type { Repair } from './ConflictDetails';

/** 临时切换到所属资源的原编辑器。返回时保留原计划供核对，修改不会替代重新预检。 */
export default function ConflictEditor({
  application: target,
  appNumber,
  repair,
  onClose,
}: {
  application: string;
  appNumber: string;
  repair: Repair;
  onClose: () => void;
}) {
  const access = useWorkspaceAccess(appNumber);
  const { item, id } = repair;
  const application = item.kind === 'HOME' ? target : billApplication(item.key);
  if (!canInspect(access, item) || (item.kind === 'REPORT' && !id))
    return (
      <AppModal
        open
        title="查看资源"
        onCancel={onClose}
        footer={<Button onClick={onClose}>返回</Button>}
      >
        {access.loading ? '正在核对访问权限' : '资源不可用或当前无权查看，请返回后重新核对。'}
      </AppModal>
    );
  const version = item.localVersion ?? undefined;
  const managed = item.code === 'DRAFT';
  if (item.kind === 'PRINT')
    return (
      <PrintTemplates
        application={application}
        access={access.reports}
        onClose={onClose}
        target={{ key: item.key, publishedVersion: version, managed }}
      />
    );
  return (
    <WorkspaceReportEditor
      editor={
        item.kind === 'HOME' ? { kind: 'HOME', application } : { kind: 'REPORT', application, id }
      }
      scope={['conflict', ...access.scope, item.key, version]}
      active
      access={access.reports}
      targetVersion={version}
      managed={managed}
      onEditing={() => undefined}
      onClose={onClose}
    />
  );
}
