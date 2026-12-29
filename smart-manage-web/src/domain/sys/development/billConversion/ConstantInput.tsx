import { useQuery } from '@tanstack/react-query';
import { Button, Flex, Input, Select, Typography } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import {
  getDatePickerValueProps,
  getDateTimePickerValueProps,
  normalizeDatePickerValue,
} from '@/domain/common/page/edit/dateFormValue';
import RefSelector from '@/domain/common/component/RefSelector';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import type { BillOption } from '../billRuntime/types';
import { billConversionApi } from './api';
import type { FieldSpec } from './mappingModel';
import { billConversionAccess } from './permissions';
import { billConversionKeys } from './queryKeys';
import type { Endpoint, Literal } from './types';

// 规则的多选固定值与基础资料 ID 回显共用 100 项上限。
const maxLiteralChoices = 100;

export interface ConstantScope extends Endpoint {
  expectedOrgId: string;
  scope: string;
  fieldId: string;
}
interface Props {
  spec: FieldSpec;
  scope?: ConstantScope;
  value?: Literal;
  onChange: (value?: Literal) => void;
  disabled: boolean;
}

function BasicInput({ spec, value, onChange, scope, disabled }: Props & { scope: ConstantScope }) {
  const multiple = spec.type === 'MULTI_REFERENCE';
  const feedback = useOperationFeedback();
  const { can } = usePermissionAccess(billConversionAccess.prefix);
  const allowed = can(billConversionAccess.permissions.constantPage) && !!scope.expectedOrgId;
  let ids: string[] = [];
  if (Array.isArray(value)) ids = value;
  else if (typeof value === 'string') ids = [value];
  const key = [...billConversionKeys.all, 'constant', scope];
  const query = useQuery({
    queryKey: [...key, ids],
    enabled: allowed && ids.length > 0,
    meta: { errorPresentation: 'local-initial' },
    queryFn: ({ signal }) =>
      billConversionApi.constantPage(
        { ...scope, pageNum: 1, pageSize: maxLiteralChoices, ids },
        signal,
      ),
  });
  // 被拒后查询仍可能持有旧资料。只保留规则中的标识，重新授权成功后再回显名称。
  const blocked = getBlockingQueryError(query);
  const records = allowed && !blocked ? query.data?.records : undefined;
  const selected = ids.map(
    (id) =>
      records?.find((item) => item.id === id) ?? {
        id,
        name: query.isFetching ? '核对中' : '不可用',
      },
  );
  return (
    <Flex vertical>
      <RefSelector<BillOption>
        key={scope.expectedOrgId}
        mode={multiple ? 'multiple' : 'default'}
        disabled={disabled || !allowed || !!blocked}
        selectorKey={key}
        displayRender={(item) => item.name}
        value={multiple ? selected : (selected[0] ?? null)}
        modalTitle={'选择' + spec.name}
        fieldNames={{ key: 'id', label: 'name' }}
        columns={[
          { title: '编码', dataIndex: 'number', width: 160 },
          { title: '名称', dataIndex: 'name' },
        ]}
        fetchFn={({ pageNum, pageSize, keyword }) =>
          billConversionApi.constantPage({ ...scope, pageNum, pageSize, keyword })
        }
        onConfirm={(items) => {
          if (items.length <= maxLiteralChoices) return true;
          feedback.warning(`固定值最多选择 ${maxLiteralChoices} 项，当前已选 ${items.length} 项`);
          return false;
        }}
        onChange={(item) => {
          if (Array.isArray(item)) onChange(item.map((record) => record.id));
          else onChange(multiple ? [] : item?.id);
        }}
      />
      {blocked && query.isEnabled && (
        <Typography.Text type="danger">
          <RequestErrorDescription error={blocked} fallbackMessage="无法核对所选资料" />
          <Button
            type="link"
            size="small"
            loading={query.isFetching}
            onClick={() => void query.refetch()}
          >
            重试
          </Button>
        </Typography.Text>
      )}
    </Flex>
  );
}

export default function ConstantInput(props: Props) {
  const { value, onChange, spec, disabled, scope } = props;
  const text = typeof value === 'string' ? value : undefined;
  if (spec.target)
    return scope && spec.target === 'BASIC' && !spec.filterFieldId ? (
      <BasicInput {...props} scope={scope} />
    ) : (
      <Typography.Text type="danger">当前引用不能设置固定值</Typography.Text>
    );
  if (spec.type === 'DATE')
    return (
      <BeijingDatePicker
        disabled={disabled}
        {...getDatePickerValueProps(text)}
        onChange={(date) => onChange(normalizeDatePickerValue(date))}
      />
    );
  if (spec.type === 'DATETIME')
    return (
      <BeijingDatePicker
        disabled={disabled}
        showTime
        {...getDateTimePickerValueProps(text?.replace('T', ' '))}
        onChange={(date) => onChange(date?.format('YYYY-MM-DDTHH:mm:ss'))}
      />
    );
  if (spec.type === 'BOOLEAN')
    return (
      <Select
        disabled={disabled}
        allowClear
        placeholder="选择布尔值"
        value={typeof value === 'boolean' ? String(value) : undefined}
        options={[
          { label: '是', value: 'true' },
          { label: '否', value: 'false' },
        ]}
        onChange={(choice) => onChange(typeof choice === 'string' ? choice === 'true' : undefined)}
      />
    );
  if (spec.type.endsWith('ENUM') && spec.options?.length) {
    const selection =
      spec.type === 'MULTI_ENUM' ? { mode: 'multiple' as const, maxCount: maxLiteralChoices } : {};
    return (
      <Select
        disabled={disabled}
        allowClear
        {...selection}
        placeholder="选择枚举项"
        value={typeof value === 'boolean' ? undefined : value}
        options={spec.options}
        onChange={(choice) => onChange(choice)}
      />
    );
  }
  return (
    <Input
      disabled={disabled}
      allowClear
      value={text ?? ''}
      maxLength={spec.maxLength ?? 4000}
      placeholder={
        spec.type === 'DECIMAL'
          ? '输入十进制数'
          : spec.type === 'INTEGER'
            ? '输入整数'
            : '输入固定值'
      }
      onChange={(event) => onChange(event.target.value)}
    />
  );
}
