import { useRef, type Key } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import RefSelector from '@/domain/common/component/RefSelector';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { openApiPlatformApi } from '../api';
import { buildCatalogTree, catalogFilterFromTreeKey } from '../catalog/catalogHierarchy';
import { OpenApiRegistrationTag } from '../catalog/OpenApiRegistrationTag';
import { openApiQueryKeys } from '../queryKeys';
import type { OpenApiGrant } from '../types';

export type GrantRecord = OpenApiGrant & Record<string, unknown>;

const grantColumns = (persisted?: Set<string>) => [
  {
    title: 'API 编码',
    dataIndex: 'apiNumber',
    width: 190,
    render: (_value: unknown, record: GrantRecord) => record.apiNumber ?? '—',
  },
  {
    title: 'API 名称',
    dataIndex: 'name',
    render: (_value: unknown, record: GrantRecord) => record.name ?? '目录记录已缺失',
  },
  { title: '版本', dataIndex: 'apiVersion', width: 84 },
  {
    title: '发布状态',
    dataIndex: 'status',
    width: 100,
    render: (_value: unknown, record: GrantRecord) => {
      // 未保存的新增授权还没有来自应用详情的实时状态，不能把选择时的旧状态当作当前值。
      if (persisted && !persisted.has(record.operationKey)) return '待保存';
      return record.status
        ? { PUBLISHED: '已发布', OFFLINE: '已下线', DRAFT: '草稿' }[record.status]
        : '—';
    },
  },
  {
    title: '注册状态',
    dataIndex: 'registrationStatus',
    width: 120,
    render: (_value: unknown, record: GrantRecord) => <OpenApiRegistrationTag release={record} />,
  },
  { title: '操作标识', dataIndex: 'operationKey', width: 240 },
];

export function OpenApiApplicationGrantTable({
  editable,
  value,
  persistedKeys,
  selectedKeys,
  onSelectionChange,
}: {
  editable: boolean;
  value: GrantRecord[];
  persistedKeys?: string[];
  selectedKeys: Key[];
  onSelectionChange: (keys: Key[]) => void;
}) {
  return (
    <EditableDetailTable<GrantRecord>
      editable={editable}
      rowKey="operationKey"
      columns={grantColumns(new Set(persistedKeys))}
      dataSource={value}
      selectedRowKeys={selectedKeys}
      onSelectedRowKeysChange={onSelectionChange}
    />
  );
}

export function OpenApiApplicationGrantSelector({
  version,
  persistedKeys,
  value,
  onChange,
}: {
  version?: number;
  persistedKeys?: string[];
  value: GrantRecord[];
  onChange: (records: GrantRecord[]) => void;
}) {
  const feedback = useOperationFeedback();
  const grantVersion = useRef<number | undefined>(undefined);
  const hierarchy = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.catalogList({ hierarchy: true }),
    queryFn: openApiPlatformApi.catalogHierarchy,
    enabled: false,
  });
  const tree = buildCatalogTree(hierarchy.data ?? []);
  return (
    <RefSelector<GrantRecord>
      value={value}
      onOpen={() => {
        grantVersion.current = version;
        void hierarchy.refetch({ cancelRefetch: false });
      }}
      onConfirm={(records) => {
        // 弹框中的旧授权不能与刷新后的版本一起整组覆盖。
        if (grantVersion.current !== version) {
          feedback.warning('应用已更新，请取消选择，重新核对最新授权后再添加');
          return false;
        }
        // 允许保留和撤销失效授权，但新增授权必须匹配当前代码。
        const existing = new Set(persistedKeys);
        const invalid = records.find(
          (entry) => entry.registrationStatus !== 'MATCHED' && !existing.has(entry.operationKey),
        );
        if (invalid) {
          feedback.warning(`无法新增授权，${invalid.operationKey} 未注册或配置不一致`);
          return false;
        }
      }}
      onChange={(records) => onChange(Array.isArray(records) ? records : [])}
      mode="tree-table-multiple"
      selectorKey={['openapi', 'grant-selector']}
      modalTitle="增加 API 授权"
      fieldNames={{ key: 'operationKey', label: 'name' }}
      displayRender={(record) =>
        record.name
          ? `${record.apiNumber} ${record.name} ${record.apiVersion}`
          : record.operationKey
      }
      treeData={tree as unknown as Record<string, unknown>[]}
      treeState={{
        loading: hierarchy.isPending || hierarchy.isFetching,
        error: getBlockingQueryError(hierarchy),
        onRetry: hierarchy.refetch,
      }}
      defaultTreeKey={tree[0]?.key}
      treeFieldNames={{ key: 'key', title: 'title', children: 'children' }}
      fetchFn={async ({ pageNum, pageSize, keyword, parentId }) => {
        const result = await openApiPlatformApi.catalogList({
          pageNum,
          pageSize,
          keyword,
          ...catalogFilterFromTreeKey(parentId),
        });
        return { records: result.records.map((release) => ({ ...release })), total: result.total };
      }}
      columns={grantColumns()}
      trigger={<EditSectionActionButton>增加</EditSectionActionButton>}
    />
  );
}
