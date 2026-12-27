import { useQuery } from '@tanstack/react-query';
import { Button, Descriptions, Space, Spin, Tag, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { openApiPlatformApi } from '../api';
import { openApiQueryKeys } from '../queryKeys';

export function OpenApiApplicationCheck({
  applicationId,
  onClose,
}: {
  applicationId: string;
  onClose: () => void;
}) {
  // 每次打开重新核对已保存的配置，不能混入当前编辑页的草稿或上次检查结果。
  const check = useQuery({
    queryKey: openApiQueryKeys.applicationCheck(applicationId),
    queryFn: ({ signal }) => openApiPlatformApi.applicationCheck(applicationId, signal),
    meta: { errorPresentation: 'local' },
    gcTime: 0,
    staleTime: 0,
  });
  return (
    <AppModal
      open
      title="接入检查"
      width={600}
      onCancel={onClose}
      footer={<Button onClick={onClose}>关闭</Button>}
    >
      {check.isFetching ? (
        <Spin />
      ) : check.error ? (
        <RequestErrorState error={check.error} onRetry={() => check.refetch()} />
      ) : (
        <Space orientation="vertical" size="middle" className="sm-openapi-check">
          <Typography.Text type="secondary">
            仅检查已保存的配置，实际连通性需由第三方系统发起调用验证。
          </Typography.Text>
          <Descriptions
            bordered
            size="small"
            column={1}
            items={check.data?.map((item) => ({
              key: item.label,
              label: item.label,
              children: (
                <>
                  {item.warning ? (
                    <Tag color="warning">提醒</Tag>
                  ) : item.passed ? (
                    <Tag color="success">通过</Tag>
                  ) : (
                    <Tag color="error">未通过</Tag>
                  )}
                  {item.message}
                </>
              ),
            }))}
          />
        </Space>
      )}
    </AppModal>
  );
}
