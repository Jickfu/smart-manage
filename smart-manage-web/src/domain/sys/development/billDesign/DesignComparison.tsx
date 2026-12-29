import { useMemo } from 'react';
import { Button, Table } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import type { BillDefinition } from '../billRuntime/types';
import type { BillDesignDetail } from './types';
import { designDiff } from './designDiff';

export default function DesignComparison({
  saved,
  model,
  close,
}: {
  saved: BillDesignDetail;
  model: BillDefinition;
  close: () => void;
}) {
  const changes = useMemo(() => designDiff(saved.definition, model), [saved, model]);
  return (
    <AppModal
      open
      width={940}
      title={model.name + ' · 对照最新草稿'}
      onCancel={close}
      footer={<Button onClick={close}>关闭</Button>}
    >
      <Table
        className="sm-bd-dialog-content"
        size="small"
        rowKey="id"
        dataSource={changes}
        pagination={{ pageSize: 10, showSizeChanger: false }}
        locale={{ emptyText: '当前设计与服务器草稿一致' }}
        columns={[
          { title: '位置', dataIndex: 'title', width: 185, ellipsis: true },
          { title: '变更项', dataIndex: 'property', width: 126, ellipsis: true },
          { title: '服务器草稿 ' + saved.version, dataIndex: 'before', ellipsis: true },
          { title: '当前编辑', dataIndex: 'after', ellipsis: true },
        ]}
      />
    </AppModal>
  );
}
