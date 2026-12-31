import { useState, type ComponentType } from 'react';
import { Button, Flex, Select, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import FunctionPicker from '../formula/FunctionPicker';
import { scalarLabel, scalarTypes, versionSignature } from '../formula/types';
import { useFunctions } from '../formula/useFunctions';
import ConstantInput, { type ConstantScope } from './ConstantInput';
import { type FieldSpec, type SourceRow } from './mappingModel';
import SourcePicker from './SourcePicker';
import type { Value } from './types';

export interface ValueControlProps {
  rows: SourceRow[];
  /** 来源条件不预设目标类型，选择来源之后再确定可用操作符。 */
  spec?: FieldSpec;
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
function initial(kind: keyof typeof kinds, spec?: FieldSpec): Value {
  switch (kind) {
    case 'FUNCTION':
      return { kind, arguments: [] };
    case 'CONDITION':
      return { kind, branches: [], otherwise: { kind: 'FIELD' } };
    case 'PARAMETER':
      return { kind, key: 'businessDate' };
    case 'LITERAL':
      return { kind, literal: spec?.type.startsWith('MULTI_') ? [] : undefined };
    default:
      return { kind };
  }
}

export type EditorProps = ValueControlProps & { value: Value };
function FunctionLabel({ value }: { value: Value }) {
  const { data } = useFunctions(!value.formula);
  return (
    value.formula?.name ??
    data?.find((item) => item.key === value.key)?.name ??
    value.key ??
    '选择函数'
  );
}

function FunctionSettings({ rows, disabled, value, spec, onChange }: EditorProps) {
  const query = useFunctions();
  const functions = query.data ?? [];
  // 其他环境导入的公式不必已在本机登记。打开时首先显示保存时的签名。
  const current = value.formula
    ? versionSignature(value.formula)
    : functions.find((item) => item.key === value.key);
  const args = value.arguments ?? [];
  return (
    <Flex vertical gap={12} className="sm-conversion-dialog-content">
      <FunctionPicker
        functions={functions}
        snapshot={value.formula}
        returnType={spec?.type}
        disabled={disabled}
        value={value.key}
        onChange={(item) =>
          onChange({
            kind: 'FUNCTION',
            key: item.key,
            formula: item.formula ?? undefined,
            arguments: item.parameters.map(() => ({ kind: 'FIELD' })),
          })
        }
      />
      {query.isError && (
        <Button type="link" onClick={() => void query.refetch()}>
          重新加载函数目录
        </Button>
      )}
      {current && (
        <Typography.Text type="secondary">
          返回{scalarLabel(current.returnType)} · 所有参数必填，任一参数为空时返回空值
          {current.description && ' · ' + current.description}
        </Typography.Text>
      )}
      {current?.parameters.map((parameter, index) => (
        <Flex vertical key={parameter.key} gap={4}>
          <Typography.Text>
            {parameter.name} · {scalarLabel(parameter.type)}
          </Typography.Text>
          <ValueControl
            level="argument"
            rows={rows}
            disabled={disabled}
            spec={{ type: parameter.type }}
            value={args[index]}
            onChange={(next) =>
              onChange({
                ...value,
                arguments: current.parameters.map((_, position) =>
                  position === index ? next : (args[position] ?? { kind: 'FIELD' }),
                ),
              })
            }
          />
        </Flex>
      ))}
    </Flex>
  );
}

export default function ValueControl({
  branchEditor: BranchEditor,
  ...props
}: ValueControlProps & { branchEditor?: ComponentType<EditorProps> }) {
  const { value, rows, scope, spec, onChange, disabled, level } = props;
  const [draft, setDraft] = useState<Value>();
  const mode = value?.kind === 'HEADER' ? 'FIELD' : value?.kind;
  const allowed: Array<keyof typeof kinds> = ['FIELD'];
  if (spec && (!spec.target || (scope && spec.target === 'BASIC' && !spec.filterFieldId)))
    allowed.push('LITERAL');
  if (!spec || spec.type === 'DATE') allowed.push('PARAMETER');
  if (!spec || (level !== 'argument' && Object.hasOwn(scalarTypes, spec.type) && !spec.target))
    allowed.push('FUNCTION');
  if (BranchEditor) allowed.push('CONDITION');
  if (spec && level !== 'argument' && !spec.required) allowed.push('NULL');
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
        {mode === 'LITERAL' && spec && (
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
              : value && <FunctionLabel value={value} />}
          </Button>
        )}
        {!mode && spec && (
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
            (spec?.name ? ' · ' + spec.name : '')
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
                  disabled={draft.kind === 'FUNCTION' && !draft.key}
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
              {BranchEditor && <BranchEditor {...props} value={draft} onChange={setDraft} />}
            </div>
          )}
        </AppModal>
      )}
    </div>
  );
}
