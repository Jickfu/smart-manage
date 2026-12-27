import { useState } from 'react';
import { Button, Space, Typography } from 'antd';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';

interface ExecutionReceiptProps {
  requestId: string;
  appNumber: string;
  detailKey: string;
  find?: (params: {
    requestId: string;
    pageNum: number;
    pageSize: number;
  }) => Promise<{ records: { id: string; requestId: string; createTime: string }[] }>;
}

/** 按请求标识查找，再用日志主键与事件时间打开详情。记录未出现前不推断事务状态。 */
export default function ExecutionReceipt({
  requestId,
  appNumber,
  detailKey,
  find,
}: ExecutionReceiptProps) {
  const feedback = useOperationFeedback();
  const [loading, setLoading] = useState(false);
  const openRecord = async () => {
    if (!find || loading) return;
    setLoading(true);
    try {
      const { records } = await find({ pageNum: 1, pageSize: 2, requestId });
      const record = records[0];
      if (records.length !== 1 || record?.requestId !== requestId) {
        feedback.warning('暂未定位到唯一执行记录，请稍后查询并核实业务数据，请勿直接重跑');
        return;
      }
      useWorkbenchStore
        .getState()
        .openBillTab(appNumber, detailKey, record.id, OperationType.VIEW, {
          createTime: record.createTime,
        });
    } catch (error) {
      feedback.fromError(error, '执行记录查询失败');
    } finally {
      setLoading(false);
    }
  };
  return (
    <Space size={4}>
      <Typography.Text title={requestId} copyable={{ text: requestId }}>
        请求 {requestId.slice(0, 8)}
      </Typography.Text>
      {find && (
        <Button type="link" size="small" loading={loading} onClick={() => void openRecord()}>
          查看记录
        </Button>
      )}
    </Space>
  );
}
