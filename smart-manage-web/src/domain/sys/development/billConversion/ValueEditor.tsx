import { useState } from 'react';
import { Button, Divider, Flex, Select, Typography } from 'antd';
import ArrowUpOutlined from '@ant-design/icons/ArrowUpOutlined';
import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import AppModal from '@/domain/common/component/AppModal';
import ConstantInput, { type ConstantScope } from './ConstantInput';
import FilterSettings from './FilterSettings';
import { type FieldSpec, type SourceRow } from './mappingModel';
import SourcePicker from './SourcePicker';
import type { Value } from './types';

interface Props {
  rows: SourceRow[];
  spec: FieldSpec;
  value?: Value;
  onChange: (value: Value) => void;
  disabled: boolean;
  scope?: ConstantScope;
  level?: 'argument' | 'branch';
}
const kinds = {
  FIELD: '源单字段',
  LITERAL: '固定值',
  PARAMETER: '运行参数',
  FUNCTION: '函数计算',
  CONDITION: '条件取值',
  NULL: '显式赋空',
};
function initial(kind: keyof typeof kinds, spec: FieldSpec): Value {
  switch (kind) {
    case 'FUNCTION':
      return {
        kind,
        key: spec.type === 'TEXT' ? 'concat.v1' : 'daysBetween.v1',
        arguments: [{ kind: 'FIELD' }, { kind: 'FIELD' }],
      };
    case 'CONDITION':
      return { kind, branches: [], otherwise: { kind: 'FIELD' } };
    case 'PARAMETER':
      return { kind, key: 'businessDate' };
    case 'LITERAL':
      return { kind, literal: spec.type.startsWith('MULTI_') ? [] : undefined };
    default:
      return { kind };
  }
}

type EditorProps = Props & { value: Value };
function FunctionSettings({ rows, disabled, value, onChange }: EditorProps) {
  const concat = value.key === 'concat.v1';
  const args = value.arguments ?? [];
  return (
    <Flex vertical gap={12} className="sm-conversion-dialog-content">
      <Typography.Text>
        {concat
          ? '文本拼接，按顺序连接两段文字'
          : '自然日差，同一天返回 0，结束日期不能早于开始日期'}
      </Typography.Text>
      {(concat ? ['前段文字', '后段文字'] : ['开始日期', '结束日期']).map((label, index) => (
        <Flex vertical key={label} gap={4}>
          <Typography.Text>{label}</Typography.Text>
          <ValueEditor
            level="argument"
            rows={rows}
            disabled={disabled}
            spec={{ type: concat ? 'TEXT' : 'DATE' }}
            value={args[index]}
            onChange={(next) =>
              onChange({
                ...value,
                arguments: [
                  index === 0 ? next : (args[0] ?? { kind: 'FIELD' }),
                  index === 1 ? next : (args[1] ?? { kind: 'FIELD' }),
                ],
              })
            }
          />
        </Flex>
      ))}
    </Flex>
  );
}

function BranchSettings({ value, onChange, ...props }: EditorProps) {
  const branches = value.branches ?? [];
  const setBranches = (next: typeof branches) => onChange({ ...value, branches: next });
  const child = { ...props, level: 'branch' as const };
  return (
    <Flex vertical gap={8} className="sm-conversion-dialog-content">
      <Typography.Text type="secondary">
        按顺序取首个满足条件的分支，均未命中时取“其余情况”。
      </Typography.Text>
      {branches.map((branch, index) => (
        <Flex vertical gap={6} key={index}>
          <Flex justify="space-between" align="center">
            <Typography.Text>分支 {index + 1}</Typography.Text>
            <Flex>
              <Button
                type="link"
                disabled={props.disabled || index === 0}
                icon={<ArrowUpOutlined />}
                onClick={() => {
                  const next = [...branches];
                  next.splice(index, 1);
                  next.splice(index - 1, 0, branch);
                  setBranches(next);
                }}
              >
                上移
              </Button>
              <Button
                type="link"
                danger
                icon={<DeleteOutlined />}
                disabled={props.disabled}
                onClick={() => setBranches(branches.filter((_, position) => position !== index))}
              >
                移除
              </Button>
            </Flex>
          </Flex>
          <FilterSettings
            required
            rows={props.rows}
            value={branch.condition}
            disabled={props.disabled}
            onChange={(condition) =>
              setBranches(
                branches.map((item, position) =>
                  index === position
                    ? { ...branch, condition: condition ?? { logic: 'ALL', conditions: [] } }
                    : item,
                ),
              )
            }
          />
          <ValueEditor
            {...child}
            value={branch.value}
            onChange={(next) =>
              setBranches(
                branches.map((item, position) =>
                  index === position ? { ...branch, value: next } : item,
                ),
              )
            }
          />
          <Divider size="small" />
        </Flex>
      ))}
      <Button
        type="dashed"
        disabled={props.disabled || branches.length >= 20}
        icon={<PlusOutlined />}
        onClick={() =>
          setBranches([
            ...branches,
            { condition: { logic: 'ALL', conditions: [] }, value: { kind: 'FIELD' } },
          ])
        }
      >
        添加分支
      </Button>
      <Typography.Text>其余情况</Typography.Text>
      <ValueEditor
        {...child}
        value={value.otherwise}
        onChange={(otherwise) => onChange({ ...value, otherwise })}
      />
    </Flex>
  );
}

export default function ValueEditor(props: Props) {
  const { value, rows, scope, spec, onChange, disabled, level } = props;
  const [draft, setDraft] = useState<Value>();
  const mode = value?.kind === 'HEADER' ? 'FIELD' : value?.kind;
  const allowed: Array<keyof typeof kinds> = ['FIELD'];
  if (!spec.target || (scope && spec.target === 'BASIC' && !spec.filterFieldId))
    allowed.push('LITERAL');
  if (spec.type === 'DATE') allowed.push('PARAMETER');
  if (level !== 'argument' && ['DECIMAL', 'INTEGER', 'TEXT'].includes(spec.type))
    allowed.push('FUNCTION');
  if (!level) allowed.push('CONDITION');
  if (level !== 'argument' && !spec.required) allowed.push('NULL');
  const expression = mode === 'FUNCTION' || mode === 'CONDITION';
  return (
    <div className="sm-conversion-value">
      <Select
        aria-label="取值方式"
        className="sm-conversion-mode"
        disabled={disabled}
        value={mode}
        placeholder="未配置"
        options={allowed.map((item) => ({
          value: item,
          label: level === 'branch' && item === 'NULL' ? '返回空值' : kinds[item],
        }))}
        onChange={(kind: keyof typeof kinds) => {
          const next = initial(kind, spec);
          if (kind === 'FUNCTION' || kind === 'CONDITION') setDraft(next);
          else onChange(next);
        }}
      />
      <div className="sm-conversion-content">
        {mode === 'FIELD' && (
          <SourcePicker
            rows={rows}
            spec={spec}
            value={value}
            onChange={onChange}
            disabled={disabled}
          />
        )}
        {mode === 'LITERAL' && (
          <ConstantInput
            scope={scope}
            spec={spec}
            value={value?.literal}
            disabled={disabled}
            onChange={(literal) => onChange({ kind: 'LITERAL', literal })}
          />
        )}
        {mode === 'PARAMETER' && <Typography.Text>本次业务日期</Typography.Text>}
        {mode === 'NULL' && (
          <Typography.Text type="secondary">
            {level === 'branch' ? '按映射的空值策略处理' : '写入空值'}
          </Typography.Text>
        )}
        {/* 只读表单也要能核对已保存的表达式。写回入口和弹框内的输入仍受 disabled 控制。 */}
        {expression && (
          <Button type="link" disabled={!value} onClick={() => setDraft(value)}>
            {mode === 'CONDITION'
              ? '配置分支（' + (value?.branches?.length ?? 0) + '）'
              : value?.key === 'concat.v1'
                ? '文本拼接'
                : '计算自然日差'}
          </Button>
        )}
        {!mode && (
          <Typography.Text type="secondary">
            {spec.defaulted ? '使用目标默认值' : spec.required ? '请选择取值方式' : '可省略'}
          </Typography.Text>
        )}
      </div>
      {draft && (
        <AppModal
          open
          title={
            (draft.kind === 'FUNCTION' ? '函数计算' : '条件取值') +
            (spec.name ? ' · ' + spec.name : '')
          }
          width={draft.kind === 'FUNCTION' ? 600 : 880}
          bodyMode={draft.kind === 'FUNCTION' ? 'scroll' : 'fixed'}
          onCancel={() => setDraft(undefined)}
          footer={
            <>
              <Button disabled={false} onClick={() => setDraft(undefined)}>
                {disabled ? '关闭' : '取消'}
              </Button>
              {!disabled && (
                <Button
                  type="primary"
                  onClick={() => {
                    onChange(draft);
                    setDraft(undefined);
                  }}
                >
                  确定
                </Button>
              )}
            </>
          }
        >
          {draft.kind === 'FUNCTION' ? (
            <FunctionSettings {...props} value={draft} onChange={setDraft} />
          ) : (
            <div className="sm-conversion-filter-scroll">
              <BranchSettings {...props} value={draft} onChange={setDraft} />
            </div>
          )}
        </AppModal>
      )}
    </div>
  );
}
