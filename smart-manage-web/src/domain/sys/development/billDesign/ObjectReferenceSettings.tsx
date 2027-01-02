import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import ReloadOutlined from '@ant-design/icons/ReloadOutlined';
import { Button, Select, Switch } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import RefSelector from '@/domain/common/component/RefSelector';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import { billObjectApi } from '../billObject/api';
import { directory, scopeKeys } from '../billObject/directory';
import { billObjectKeys } from '../billObject/queryKeys';
import type { BillObjectDetail, BillObjectSummary } from '../billObject/types';
import type { BillObjectReference } from '../billRuntime/types';
import { maxProperties, objectFields, propertyType } from './referenceModel';
import Property from './Property';
import FieldSelector from './FieldSelector';
import { useReferenceCatalog } from './useReferenceCatalog';

type Row = Pick<BillObjectSummary, 'objectKey' | 'name' | 'version'>;

interface Props {
  ownerKey: string;
  value?: BillObjectReference | null;
  installed?: boolean;
  onChange: (next: BillObjectReference | null) => void;
  treeOnly?: boolean;
  globalOnly?: boolean;
  pickerOnly?: boolean;
  children?: (detail?: BillObjectDetail) => ReactNode;
}

/** 选对象、编辑引用契约分两步。只记录公开描述中的标识和选中属性，不复制目标单据的设计稿。 */
export default function ObjectReferenceSettings({
  ownerKey,
  treeOnly,
  globalOnly,
  pickerOnly,
  value,
  installed,
  onChange,
  children,
}: Props) {
  const catalog = useReferenceCatalog(true);
  const { error, loading } = catalog;
  const records = catalog.records.filter(
    (item) =>
      item.objectKey !== ownerKey &&
      (!treeOnly ||
        (item.definitionSource === 'METADATA' && item.masterData?.structure === 'TREE')) &&
      (!globalOnly || item.masterData?.scope === 'GLOBAL'),
  );
  const selected = records.find((item) => item.objectKey === value?.objectKey);
  const query = useQuery({
    queryKey: billObjectKeys.detail(selected?.objectKey ?? '', selected?.version ?? 0),
    queryFn: ({ signal }) => billObjectApi.detail(selected!.objectKey, signal),
    enabled: !!selected && !pickerOnly,
    meta: { errorPresentation: 'local-initial' },
  });
  const detailError = pickerOnly ? null : getBlockingQueryError(query);
  const detail =
    !pickerOnly && selected && !detailError && query.data?.operations.includes('REFERENCE')
      ? query.data
      : undefined;
  const { names, properties } = detail ? objectFields(detail) : { names: [], properties: [] };
  const available = new Map(properties.map((item) => [item.id, item]));
  const stale = !!value && detail && value.version !== detail.version;
  const missingName = value?.nameFieldId && !names.some((item) => item.id === value.nameFieldId);
  const removed = value?.properties.filter((item) => !available.has(item.id)) ?? [];
  const missing = missingName || removed.length > 0;
  const fieldKeys = new Map(detail?.fields.map((item) => ['field:' + item.id, item.key]));
  const snapshots = new Map(value?.properties.map((item) => [item.id, item]));
  function reload() {
    catalog.refresh();
    if (selected && !pickerOnly) void query.refetch();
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
  const picker = (
    <RefSelector<Row>
      selectorKey={[
        ...billObjectKeys.lists(),
        'reference',
        ownerKey,
        treeOnly,
        globalOnly,
        records.map((item) => [item.objectKey, item.version]),
      ]}
      mode="tree-table"
      modalTitle={treeOnly ? '选择树形基础资料' : '选择业务对象'}
      placeholder={treeOnly ? '选择已发布的树形基础资料' : '选择业务对象'}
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
        {
          title: '对象类型',
          dataIndex: 'objectKind',
          width: 96,
          render: (kind: unknown) => (kind === 'MASTER_DATA' ? '基础资料' : '单据'),
        },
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
  );
  return (
    <>
      {pickerOnly ? picker : <Property title="业务对象">{picker}</Property>}
      {error || detailError ? (
        <Property title="加载失败">
          <RequestErrorDescription error={error ?? detailError} />
          <Button type="link" size="small" onClick={reload}>
            重试
          </Button>
        </Property>
      ) : (
        !pickerOnly &&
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
                loading={catalog.fetching || query.isFetching}
                onClick={reload}
              />
            )}
          </Property>
        )
      )}
      {value && detail && (
        <>
          {missing && (
            <Property title="属性变更">
              请先移除已失效的{missingName ? '名称字段' : ''}
              {missingName && removed.length ? '和' : ''}
              {removed.length
                ? '引用属性「' + removed.map((item) => item.name).join('、') + '」'
                : ''}
            </Property>
          )}
          {detail.masterData?.structure === 'TREE' && !treeOnly && (
            <Property title="仅选末级">
              <Switch
                size="small"
                aria-label="仅选末级"
                checked={!!value.leafOnly}
                onChange={(leafOnly) => onChange({ ...value, leafOnly })}
              />
            </Property>
          )}
          {!detail.masterData && (
            <Property title="名称字段">
              <FieldSelector
                aria-label="名称字段"
                allowClear
                placeholder="单据编号"
                value={value.nameFieldId ?? undefined}
                options={names.map((item) => ({
                  value: item.id,
                  label: item.name + ' · ' + item.key,
                  disabled: !!stale,
                }))}
                onChange={(nameFieldId) => onChange({ ...value, nameFieldId: nameFieldId ?? null })}
              />
            </Property>
          )}
          <Property title="引用属性">
            <Select
              aria-label="引用属性"
              mode="multiple"
              maxCount={maxProperties}
              showSearch={{ optionFilterProp: ['label', 'value'] }}
              placeholder={detail.masterData ? '选择资料属性' : '选择单头属性'}
              popupMatchSelectWidth={320}
              status={removed.length ? 'warning' : undefined}
              value={value.properties.map((item) => item.id)}
              options={[...properties, ...removed].map((item) => {
                // 升级前已选项仍代表旧版快照。失效项保持可移除，不把新版同名字段误认为原有绑定。
                const snapshot = snapshots.get(item.id);
                const shown = stale && snapshot ? snapshot : item;
                const code = stale && snapshot ? item.id : (fieldKeys.get(item.id) ?? item.id);
                return {
                  value: item.id,
                  label: [
                    available.has(item.id) ? shown.name : '已失效 · ' + shown.name,
                    code,
                    propertyType(shown.type),
                  ].join(' · '),
                  disabled: !!stale && !snapshot,
                };
              })}
              onChange={(ids: string[]) => {
                onChange({
                  ...value,
                  properties: ids.map((id) => snapshots.get(id) ?? available.get(id)!),
                });
              }}
            />
          </Property>
        </>
      )}
      {children?.(stale ? undefined : detail)}
    </>
  );
}
