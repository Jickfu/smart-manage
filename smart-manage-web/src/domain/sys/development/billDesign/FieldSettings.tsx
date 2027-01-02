import { useQuery } from '@tanstack/react-query';
import { Input, InputNumber, Select, Switch } from 'antd';
import { basicDataApi } from '@/domain/sys/base/basicData/api';
import { basicDataQueryKeys } from '@/domain/sys/base/basicData/queryKeys';
import type { BillField } from '../billRuntime/types';
import { fieldTypes, columnName } from './model';
import Property from './Property';

function BasicCategory({
  value,
  onChange,
}: {
  value?: string | null;
  onChange: (value: string) => void;
}) {
  const categories = useQuery({
    queryKey: basicDataQueryKeys.tree(),
    queryFn: basicDataApi.categoryTree,
  });
  return (
    <Select
      aria-label="资料分类"
      value={value ?? undefined}
      onChange={onChange}
      loading={categories.isLoading}
      popupMatchSelectWidth={320}
      showSearch={{ optionFilterProp: ['label', 'value'] }}
      placeholder="选择资料分类"
      options={categories.data?.flatMap((domain) =>
        domain.children.map((category) => ({
          label:
            domain.name +
            ' / ' +
            category.name +
            ' · ' +
            category.number +
            (category.enabled ? '' : '（已停用）'),
          value: category.number,
          disabled: !category.enabled,
        })),
      )}
    />
  );
}

export default function FieldSettings({
  field,
  identity,
  installed,
  update,
}: {
  field: BillField;
  identity?: boolean;
  installed?: BillField;
  update: (patch: Partial<BillField>) => void;
}) {
  return (
    <>
      <Property title="字段名称">
        <Input
          aria-label="字段名称"
          maxLength={100}
          value={field.name}
          onChange={(event) => update({ name: event.target.value })}
        />
      </Property>
      <Property title="业务键">
        {installed || identity ? (
          <span title={identity ? '基础资料固定字段' : '已发布，不可修改'}>{field.key}</span>
        ) : (
          <Input
            aria-label="字段业务键"
            value={field.key}
            maxLength={30}
            onChange={(event) => {
              const key = event.target.value;
              update({
                key,
                ...(columnName(field.key) === field.column ? { column: columnName(key) } : {}),
              });
            }}
          />
        )}{' '}
      </Property>
      <Property title="物理列">
        {installed || identity ? (
          <span title={identity ? '基础资料固定字段' : '已发布，不能直接修改'}>{field.column}</span>
        ) : (
          <Input
            aria-label="物理列"
            value={field.column ?? ''}
            maxLength={50}
            onChange={(event) => update({ column: event.target.value })}
          />
        )}{' '}
      </Property>
      <Property title="字段类型">
        {installed || identity ? (
          <span title={identity ? '基础资料固定字段' : '已发布，不可修改'}>
            {fieldTypes[field.type]}
          </span>
        ) : (
          <Select
            aria-label="字段类型"
            value={field.type}
            options={Object.entries(fieldTypes).map(([value, label]) => ({ value, label }))}
            onChange={(type: BillField['type']) => update({ type })}
          />
        )}{' '}
      </Property>
      <Property title="必填">
        {installed || identity ? (
          <span title={identity ? '基础资料固定字段' : '已发布，不能直接修改'}>
            {field.required ? '是' : '否'}
          </span>
        ) : (
          <Switch
            aria-label="必填"
            size="small"
            checked={field.required ?? false}
            onChange={(required) => update({ required })}
          />
        )}{' '}
      </Property>
      {field.type === 'TEXT' && (
        <Property title="最大长度">
          <InputNumber
            aria-label="最大长度"
            min={installed ? (installed.maxLength ?? 255) : 1}
            max={4000}
            precision={0}
            value={field.maxLength ?? null}
            placeholder="255"
            onChange={(maxLength) => update({ maxLength: maxLength ?? installed?.maxLength })}
          />
        </Property>
      )}
      {field.type === 'DECIMAL' && (
        <>
          <Property title="总位数">
            {installed ? (
              <span title={identity ? '基础资料固定字段' : '已发布，不能直接修改'}>
                {field.precision ?? 16}
              </span>
            ) : (
              <InputNumber
                aria-label="总位数"
                min={1}
                max={18}
                precision={0}
                value={field.precision ?? null}
                placeholder="16"
                onChange={(precision) => update({ precision })}
              />
            )}{' '}
          </Property>
          <Property title="小数位数">
            {installed ? (
              <span title={identity ? '基础资料固定字段' : '已发布，不能直接修改'}>
                {field.scale ?? 2}
              </span>
            ) : (
              <InputNumber
                aria-label="小数位数"
                min={0}
                max={8}
                precision={0}
                value={field.scale ?? null}
                placeholder="2"
                onChange={(scale) => update({ scale })}
              />
            )}{' '}
          </Property>
        </>
      )}
      {(field.type === 'BASIC' || field.target === 'BASIC') && (
        <Property title="资料分类">
          {installed ? (
            <span title={identity ? '基础资料固定字段' : '已发布，不可修改'}>{field.category}</span>
          ) : (
            <BasicCategory value={field.category} onChange={(category) => update({ category })} />
          )}{' '}
        </Property>
      )}
      {(field.type === 'USER' || field.type === 'ORG') && (
        <Property title="引用对象">{fieldTypes[field.type]}</Property>
      )}
    </>
  );
}
