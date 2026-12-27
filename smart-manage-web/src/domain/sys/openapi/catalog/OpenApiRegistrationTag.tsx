import { Tag, Tooltip } from 'antd';
import type { OpenApiRelease } from '../types';

const labels = {
  MATCHED: '已注册',
  MISSING: '未注册',
  MISMATCH: '配置不一致',
};

export function OpenApiRegistrationTag({
  release,
}: {
  release: Pick<OpenApiRelease, 'registrationStatus' | 'registrationReason'>;
}) {
  return (
    <Tooltip title={release.registrationReason}>
      <Tag color={release.registrationStatus === 'MATCHED' ? 'processing' : 'error'}>
        {labels[release.registrationStatus]}
      </Tag>
    </Tooltip>
  );
}
