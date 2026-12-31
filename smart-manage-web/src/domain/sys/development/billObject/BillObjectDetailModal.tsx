import { useEffect, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Descriptions, Flex, Input, Select, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { baseReferenceProperties, fieldTypes } from '../billRuntime/fieldTypes';
import { structures, masterScopes, objectKindLabels } from '../billRuntime/masterLabels';
import { billObjectApi } from './api';
import { billObjectKeys } from './queryKeys';
import {
  describeOperations,
  sourceLabels,
  type BillObjectDetail,
  type BillObjectField,
  type BillObjectSummary,
} from './types';
import './billObject.css';

// 目录展示存储的业务数据类型。天数、数量和金额都可以采用 DECIMAL。
const typeLabels: Record<string, string> = { ...fieldTypes, DECIMAL: '小数', DATETIME: '日期时间' };
const targetLabels: Record<string, string> = { ...fieldTypes, APP: '应用', BILL: '业务对象' };
const propertyLabels = Object.fromEntries(
  baseReferenceProperties.map(({ id, name }) => [id, name]),
);

function attributes(field: BillObjectField) {
  if (field.target) {
    const target = targetLabels[field.target] ?? field.target;
    if (field.objectRef)
      return target + ' · ' + field.objectRef.objectKey + ' V' + field.objectRef.version;
    return field.category ? target + ' · ' + field.category : target;
  }
  if (field.options.length) return field.options.length + ' 个选项';
  if (field.maxLength != null) return '最长 ' + field.maxLength + ' 字符';
  if (field.precision != null) return '共 ' + field.precision + ' 位，小数 ' + field.scale + ' 位';
  return '—';
}

interface FieldRow {
  entity: string;
  entityKey: string;
  key: string;
  name: string;
  type: string;
  writable: boolean;
  required: boolean;
  attributes: string;
  field?: BillObjectField;
}

// 公共摘要由 BillPage.Item 单独提供，业务日期随创建命令传入，不属于单头自定义字段。
function systemFields(detail: BillObjectDetail): FieldRow[] {
  const canCreate = detail.operations.includes('CREATE_DRAFT');
  const master = detail.masterData;
  const fields = master
    ? [
        { key: 'id', name: '资料标识', type: '整数' },
        { key: 'number', name: '编码', type: '文本' },
        ...(master.structure === 'TREE' ? [{ key: 'parentId', name: '上级', type: '引用' }] : []),
        { key: 'enabled', name: '使用状态', type: '布尔' },
        { key: 'version', name: '数据版本', type: '整数' },
      ]
    : [
        { key: 'id', name: '单据标识', type: '整数' },
        { key: 'number', name: '单据编号', type: '文本' },
        { key: 'bizDate', name: '业务日期', type: '日期' },
        { key: 'billStatus', name: '单据状态', type: '文本' },
        { key: 'version', name: '数据版本', type: '整数' },
      ];
  return fields.map((item) => ({
    ...item,
    entity: '系统字段',
    entityKey: ':system',
    writable: canCreate && item.key === 'bizDate',
    required: canCreate && item.key === 'bizDate',
    attributes: item.key === 'bizDate' ? '业务日期参数' : '系统维护',
  }));
}

function rowsOf(detail: BillObjectDetail) {
  const rows: FieldRow[] = [];
  for (const section of [
    { key: 'head', name: detail.masterData ? '基本资料' : '单据头', fields: detail.fields },
    ...detail.entries,
  ]) {
    for (const field of section.fields) {
      rows.push({
        entity: section.name,
        entityKey: section.key,
        name: field.name,
        key: field.key,
        type: typeLabels[field.type] ?? field.type,
        required: field.required,
        writable: field.writable,
        attributes: attributes(field),
        field,
      });
    }
  }
  return [...rows, ...systemFields(detail)];
}

const columns: ColumnsType<FieldRow> = [
  { title: '所属实体', dataIndex: 'entity', ellipsis: true, width: 128 },
  { title: '字段名称', dataIndex: 'name', ellipsis: true, width: 146 },
  { title: '业务键', dataIndex: 'key', ellipsis: true, width: 175 },
  { title: '数据类型', dataIndex: 'type', ellipsis: true, width: 124 },
  {
    title: '保存必填',
    dataIndex: 'required',
    ellipsis: true,
    width: 90,
    render: (required: boolean) => (required ? '是' : '否'),
  },
  {
    title: '创建可写',
    dataIndex: 'writable',
    ellipsis: true,
    width: 90,
    render: (writable: boolean) => (writable ? '是' : '否'),
  },
  { title: '字段属性', dataIndex: 'attributes', ellipsis: true },
];

function FieldAttributes({ row }: { row: FieldRow }) {
  const field = row.field;
  if (!field) return null;
  return (
    <Flex vertical gap="small" className="sm-bill-object-attributes">
      <Flex gap="large" wrap>
        <span>实体键　{row.entityKey}</span>
        <span>字段标识　{field.id}</span>
        <span>有默认值　{field.defaulted ? '是' : '否'}</span>
        {field.target && <span>引用对象　{row.attributes}</span>}
        {field.objectRef && <span>名称字段　{field.objectRef.nameFieldId || '对象默认名称'}</span>}
      </Flex>
      {field.referenceProperties.length > 0 && (
        <Flex gap="small" wrap>
          <span>引用属性</span>
          {field.referenceProperties.map((property) => {
            const item = field.objectRef?.properties.find((option) => option.id === property);
            return (
              <Tag key={property}>
                {item?.name ?? propertyLabels[property]}（{property}）
                {item && ' · ' + (typeLabels[item.type] ?? item.type)}
              </Tag>
            );
          })}
        </Flex>
      )}
      {field.options.length > 0 && (
        <Flex gap="small" wrap>
          <span>枚举项</span>
          {field.options.map((item) => (
            <Tag key={item.value}>
              {item.label}（{item.value}）{item.disabled && ' · 已停用'}
            </Tag>
          ))}
        </Flex>
      )}
    </Flex>
  );
}

function Structure({ detail }: { detail: BillObjectDetail }) {
  const [entity, setEntity] = useState(':all');
  const [keyword, setKeyword] = useState('');
  const rows = useMemo(() => rowsOf(detail), [detail]);
  const search = keyword.toLowerCase().trim();
  const filtered = rows.filter(
    (row) =>
      (entity === ':all' || row.entityKey === entity) &&
      (row.name.toLowerCase().includes(search) || row.key.toLowerCase().includes(search)),
  );
  return (
    <>
      <Descriptions
        size="small"
        column={3}
        items={[
          { key: 'key', label: '对象键', children: detail.objectKey, span: 2 },
          { key: 'version', label: '定义版本', children: 'V' + detail.version },
          {
            key: 'operations',
            label: '支持的操作',
            children: describeOperations(detail.operations),
            span: 2,
          },
          { key: 'source', label: '定义来源', children: sourceLabels[detail.definitionSource] },
          {
            key: 'kind',
            label: '对象类型',
            children: objectKindLabels[detail.objectKind ?? 'BILL'],
          },
          ...(detail.masterData
            ? [
                {
                  key: 'structure',
                  label: '资料结构',
                  children: structures.find((item) => item.value === detail.masterData?.structure)
                    ?.label,
                },
                {
                  key: 'scope',
                  label: '使用范围',
                  children: masterScopes.find((item) => item.value === detail.masterData?.scope)
                    ?.label,
                },
              ]
            : []),
        ]}
      />
      <Flex justify="space-between" align="center" gap="middle">
        <Select
          aria-label="选择实体"
          className="sm-bill-object-filter"
          value={entity}
          onChange={setEntity}
          options={[
            { value: ':all', label: '全部实体' },
            { value: 'head', label: detail.masterData ? '基本资料' : '单据头' },
            ...detail.entries.map((entry) => ({
              value: entry.key,
              label: entry.name + ' · ' + entry.key,
            })),
            { value: ':system', label: '系统字段' },
          ]}
        />
        <Input
          className="sm-bill-object-filter"
          placeholder="搜索字段名称或业务键"
          allowClear
          value={keyword}
          onChange={(event) => setKeyword(event.target.value)}
        />
      </Flex>
      <Table<FieldRow>
        className="sm-list-table sm-table-fill"
        size="small"
        rowKey={(row) => row.entityKey + ':' + row.key}
        columns={columns}
        dataSource={filtered}
        pagination={false}
        scroll={{ y: 1 }}
        expandable={{
          rowExpandable: (row) => Boolean(row.field),
          expandedRowRender: (row) => <FieldAttributes row={row} />,
        }}
      />
    </>
  );
}

interface Props {
  object: Pick<BillObjectSummary, 'name' | 'objectKey' | 'version'>;
  onClose: () => void;
}

export default function BillObjectDetailModal({ object, onClose }: Props) {
  const client = useQueryClient();
  const query = useQuery({
    queryKey: billObjectKeys.detail(object.objectKey, object.version),
    queryFn: ({ signal }) => billObjectApi.detail(object.objectKey, signal),
    // 每次打开都重新核验可用性。弹框内切换到已取得的同版快照时，直接复用该快照。
    refetchOnMount: 'always',
    staleTime: Infinity,
    meta: { errorPresentation: 'local-initial' },
  });
  const { data: detail, isSuccess, isFetchedAfterMount } = query;
  useEffect(() => {
    if (!isSuccess || !isFetchedAfterMount || detail.version === object.version) return;
    // 详情只返回当前发布版。先填充新版本缓存，再单独刷新列表，避免连带刷新本次详情。
    client.setQueryData(billObjectKeys.detail(detail.objectKey, detail.version), detail);
    void client.invalidateQueries({ queryKey: billObjectKeys.lists() });
  }, [client, detail, isSuccess, isFetchedAfterMount, object.version]);
  const error = getBlockingQueryError(query);
  return (
    <AppModal
      open
      title={!error && detail ? detail.name : object.name}
      onCancel={onClose}
      width={1040}
      bodyMode="fixed"
      footer={null}
      draggable
    >
      <div className="sm-bill-object-detail">
        {error ? (
          <RequestErrorState error={error} onRetry={() => query.refetch()} />
        ) : detail ? (
          <Structure key={detail.version} detail={detail} />
        ) : (
          <Spin />
        )}
      </div>
    </AppModal>
  );
}
