import type { ConfirmOperation } from '@/domain/common/component/operationConfirmTypes';
import type { OrgImpactVO, OrgStateAction } from './types';
import './OrgImpact.css';

export const stateLabels = {
  enable: '启用',
  disable: '禁用',
  archive: '封存',
  unarchive: '解封',
} as const;

type Operation = OrgStateAction | 'save';
type ImpactContext = { affectsCurrent?: boolean; parentChanged?: boolean };
const consequences: Record<Operation, string> = {
  save: '请核对调整后的组织信息和关联业务。',
  enable: '启用后，该组织的有效任职将恢复授权。',
  disable: '禁用后，该组织的任职授权暂停，现有引用保留。',
  archive: '封存后组织将同时禁用，不能编辑或作为上级。',
  unarchive: '解封后组织仍保持禁用，需要单独启用。',
};

function renderImpactSummary(action: Operation, impact: OrgImpactVO, context: ImpactContext) {
  const references = impact.references.filter((item) => item.count > 0);
  const visible = impact.items.slice(0, 4);
  return (
    <div className="sm-org-impact">
      {impact.blockers.length ? (
        <div className="sm-org-impact-blockers">
          {impact.blockers.map((message) => (
            <div key={message}>{message}</div>
          ))}
        </div>
      ) : (
        <div>
          {context.parentChanged
            ? '组织移动后，按“当前组织及下级”授权的可见范围将随新层级变化。'
            : consequences[action]}
          {context.affectsCurrent && (
            <strong>本次包含当前任职组织，操作后需从右上角头像切换组织。</strong>
          )}
        </div>
      )}
      <div>
        {visible.map((item) => (
          <div key={item.id}>
            {item.namePath}（{item.numberPath}）
            {action === 'save' &&
              (item.namePath !== item.targetNamePath ||
                item.numberPath !== item.targetNumberPath) && (
                <div>
                  调整后为 {item.targetNamePath}（{item.targetNumberPath}）
                </div>
              )}
          </div>
        ))}
        {visible.length < impact.items.length && (
          <div>另有 {impact.items.length - visible.length} 个组织</div>
        )}
      </div>
      <div>
        <div>
          {action === 'save'
            ? `统计本组织及其 ${impact.descendantCount} 个下级组织。`
            : `仅变更所选组织，另有 ${impact.descendantCount} 个下级未选中。`}
        </div>
        <div>
          主职 {impact.primaryUserCount} 人（已启用 {impact.enabledPrimaryUserCount} 人），兼职{' '}
          {impact.secondaryUserCount} 人。
        </div>
        {references.map((item) => (
          <div key={item.label}>
            {item.label} {item.count} 个
          </div>
        ))}
      </div>
    </div>
  );
}

/** 阻断原因也使用统一确认窗口展示，两个关闭入口均不得提交。 */
export async function confirmOrgImpact(
  confirm: ConfirmOperation,
  action: Operation,
  impact: OrgImpactVO,
  context: ImpactContext,
) {
  const blocked = impact.blockers.length > 0;
  const label = action === 'save' ? '调整' : stateLabels[action];
  const destructive = action === 'archive' || action === 'disable';
  const defaultType = destructive ? 'destructive' : 'normal';
  const confirmation = action === 'save' ? '确认保存' : `确认${label}`;
  const accepted = await confirm({
    type: blocked || action === 'save' ? 'warning' : defaultType,
    title: blocked ? `暂不能${label}组织` : `确认${label} ${impact.items.length} 个组织？`,
    description: renderImpactSummary(action, impact, context),
    confirmText: blocked ? '知道了' : confirmation,
  });
  return accepted && !blocked;
}
