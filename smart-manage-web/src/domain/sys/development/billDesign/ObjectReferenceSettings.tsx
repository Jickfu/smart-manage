import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import ReloadOutlined from '@ant-design/icons/ReloadOutlined';
import { Button, Select } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import RefSelector from '@/domain/common/component/RefSelector';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { billObjectApi } from '../billObject/api';
import { directory, scopeKeys } from '../billObject/directory';
import { billObjectAccess } from '../billObject/permissions';
import { billObjectKeys } from '../billObject/queryKeys';
import type { BillObjectDetail, BillObjectSummary } from '../billObject/types';
import type { BillObjectReference } from '../billRuntime/types';
import { maxProperties, objectFields, propertyType } from './referenceModel';
import Property from './Property';

type Row = Pick<BillObjectSummary, 'objectKey' | 'name' | 'version'>;

interface Props {
  ownerKey: string;
  value?: BillObjectReference | null;
  installed?: boolean;
  onChange: (next: BillObjectReference | null) => void;
  children: (detail?: BillObjectDetail) => ReactNode;
}

/** 选对象、编辑引用契约分两步。只记录公开描述中的标识和选中属性，不复制目标单据的设计稿。 */
export default function ObjectReferenceSettings({
  ownerKey,
  value,
  installed,
  onChange,
  children,
}: Props) {
  const access = usePermissionAccess(billObjectAccess.prefix);
  const permissions = billObjectAccess.permissions;
  const allowed = access.can(permissions.list) && access.can(permissions.detail);
  const catalog = useQuery({
    queryKey: billObjectKeys.lists(),
    queryFn: ({ signal }) => billObjectApi.list(signal),
    enabled: allowed,
    meta: { errorPresentation: 'local-initial' },
  });
  const error =
    access.error ??
    (!access.loading && !allowed ? createAccessDeniedError('无权读取业务对象目录及详情') : null) ??
    getBlockingQueryError(catalog);
  const records =
    allowed && !error
      ? (catalog.data?.filter(
          (item) => item.objectKey !== ownerKey && item.operations.includes('REFERENCE'),
        ) ?? [])
      : [];
  const selected = records.find((item) => item.objectKey === value?.objectKey);
  const query = useQuery({
    queryKey: billObjectKeys.detail(selected?.objectKey ?? '', selected?.version ?? 0),
    queryFn: ({ signal }) => billObjectApi.detail(selected!.objectKey, signal),
    enabled: !!selected,
    meta: { errorPresentation: 'local-initial' },
  });
  const detailError = getBlockingQueryError(query);
  const detail =
    selected && !detailError && query.data?.operations.includes('REFERENCE')
      ? query.data
      : undefined;
  const { names, properties } = detail ? objectFields(detail) : { names: [], properties: [] };
  const available = new Map(properties.map((item) => [item.id, item]));
  const stale = !!value && detail && value.version !== detail.version;
  const missing =
    !!value &&
    detail &&
    ((value.nameFieldId && !names.some((item) => item.id === value.nameFieldId)) ||
      value.properties.some((item) => !available.has(item.id)));
  function reload() {
    if (!allowed) void access.refetch();
    else {
      void catalog.refetch();
      if (selected) void query.refetch();
    }
  }
  function upgrade() {
    if (!value || !detail || missing) return;
    onChange({
      ...value,
      version: detail.version,
      properties: value.properties.map((item) => available.get(item.id)!),
    });
  }
  function select(record: Row | Row[] | null) {
    const row = Array.isArray(record) ? record[0] : record;
    if (!row) return onChange(null);
    if (value?.objectKey === row.objectKey) {
      if (stale) upgrade();
      return;
    }
    const current = records.find((item) => item.objectKey === row.objectKey);
    if (current)
      onChange({ objectKey: current.objectKey, version: current.version, properties: [] });
  }
  const loading = access.loading || catalog.isLoading;
  return (
    <>
      <Property title="业务对象">
        <RefSelector<Row>
          selectorKey={[
            ...billObjectKeys.lists(),
            'reference',
            ownerKey,
            records.map((item) => [item.objectKey, item.version]),
          ]}
          mode="tree-table"
          modalTitle="选择业务对象"
          placeholder="选择业务对象"
          disabled={installed || !!error}
          treeData={directory(records).treeData}
          treeState={{ loading, error, onRetry: reload }}
          defaultTreeKey="all"
          fieldNames={{ key: 'objectKey', label: 'name' }}
          value={
            selected ??
            (value
              ? { objectKey: value.objectKey, name: value.objectKey, version: value.version }
              : null)
          }
          displayRender={(item) => item.name}
          onOpen={reload}
          onChange={select}
          columns={[
            { title: '对象名称', dataIndex: 'name', width: 145 },
            { title: '对象键', dataIndex: 'objectKey' },
            { title: '领域', dataIndex: 'domainName', width: 100 },
            { title: '应用', dataIndex: 'appName', width: 110 },
            { title: '版本', dataIndex: 'version', width: 64 },
          ]}
          fetchFn={async ({ pageNum, pageSize, keyword, parentId }) => {
            const search = keyword?.trim().toLowerCase() ?? '';
            const rows = records.filter(
              (item) =>
                (!parentId || parentId === 'all' || scopeKeys(item).includes(parentId)) &&
                (item.name.toLowerCase().includes(search) ||
                  item.objectKey.toLowerCase().includes(search)),
            );
            return {
              records: rows.slice((pageNum - 1) * pageSize, pageNum * pageSize),
              total: rows.length,
            };
          }}
        />
      </Property>
      {error || detailError ? (
        <Property title="加载失败">
          <RequestErrorDescription error={error ?? detailError} />
          <Button type="link" size="small" onClick={reload}>
            重试
          </Button>
        </Property>
      ) : (
        value && (
          <Property title="对象版本">
            V{value.version}
            {stale && (
              <Button type="link" size="small" disabled={!!missing} onClick={upgrade}>
                更新到 V{detail.version}
              </Button>
            )}
            {!detail && !loading && !query.isLoading && ' · 对象不可引用'}
            {!stale && (
              <Button
                type="link"
                size="small"
                aria-label="检查对象版本"
                title="检查对象版本"
                icon={<ReloadOutlined />}
                loading={catalog.isFetching || query.isFetching}
                onClick={reload}
              />
            )}
          </Property>
        )
      )}
      {value && detail && (
        <>
          {missing && <Property title="属性变更">请先移除已失效的名称字段或引用属性</Property>}
          <Property title="名称字段">
            <Select
              aria-label="名称字段"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              placeholder="单据编号"
              popupMatchSelectWidth={280}
              value={value.nameFieldId ?? undefined}
              options={names.map((item) => ({
                value: item.id,
                label: item.name + ' · ' + item.key,
                disabled: !!stale,
              }))}
              onChange={(nameFieldId) => onChange({ ...value, nameFieldId: nameFieldId ?? null })}
            />
          </Property>
          <Property title="引用属性">
            <Select
              aria-label="引用属性"
              mode="multiple"
              maxCount={maxProperties}
              showSearch={{ optionFilterProp: 'label' }}
              placeholder="选择单头属性"
              popupMatchSelectWidth={280}
              value={value.properties.map((item) => item.id)}
              options={properties.map((item) => ({
                value: item.id,
                label: item.name + ' · ' + propertyType(item.type),
                disabled: !!stale && !value.properties.some((selected) => selected.id === item.id),
              }))}
              onChange={(ids: string[]) => {
                // 仅主动升级才刷新已选属性快照，手动移除失效项时仍保留其他选择。
                const prior = new Map(value.properties.map((item) => [item.id, item]));
                onChange({
                  ...value,
                  properties: ids.map((id) => prior.get(id) ?? available.get(id)!),
                });
              }}
            />
          </Property>
        </>
      )}
      {children(detail)}
    </>
  );
}
