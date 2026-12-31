import { useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Button, Flex, Form, Input, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { appWorkspaceApi } from '../appWorkspace/api';
import type { WorkspaceAccess } from '../appWorkspace/useWorkspaceAccess';
import {
  scalarLabel,
  typeOptions,
  type FormulaDraft,
  type FormulaSignature,
  type FormulaVersion,
} from './types';
import { formulaKeys } from './useFunctions';
import { directFunctionKeys } from './expression';
import FunctionPicker from './FunctionPicker';
import { ExampleTable, ParameterTable } from './FormulaTables';

export interface EditorSelection {
  item?: FormulaSignature;
  entry?: FormulaVersion;
  previous?: FormulaVersion;
  next?: boolean;
}

function initial({ item, entry, next }: EditorSelection): FormulaDraft {
  const parameters = item?.parameters ?? [{ key: 'amount', name: '金额', type: 'DECIMAL' }];
  return {
    id: next ? undefined : entry?.id,
    version: next ? undefined : entry?.version,
    number: entry?.number ?? item?.key ?? '',
    revision: (entry?.revision ?? 1) + (next ? 1 : 0),
    name: item?.name ?? '',
    description: item?.description,
    parameters,
    returnType: item?.returnType ?? 'DECIMAL',
    expression: item?.formula?.expression ?? '',
    tests: entry?.tests ?? [{ arguments: parameters.map(() => null) }],
  };
}
interface Props {
  selection: EditorSelection;
  functions: FormulaSignature[];
  access: WorkspaceAccess['formulas'];
  onClose: () => void;
}
export default function FormulaEditor({ selection, functions, access, onClose }: Props) {
  const { entry, item, previous, next } = selection;
  const editable = access.save && (!item || !!next || (!!entry && !entry.released));
  const [draft, setDraft] = useState(() => initial(selection));
  const [dirty, setDirty] = useState(false);
  const [form] = Form.useForm();
  const range = useRef({ start: draft.expression.length, end: draft.expression.length });
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const save = useCommandMutation({
    mutationFn: appWorkspaceApi.saveFormula,
    successMessage: '公式草稿已保存',
    onSuccess: async () => {
      onClose();
      await client.invalidateQueries({ queryKey: formulaKeys.versions });
    },
  });
  const simulate = useCommandMutation({ mutationFn: appWorkspaceApi.simulateFormula });
  const busy = save.isPending || simulate.isPending;
  const locked = busy || !editable;
  function update(patch: Partial<FormulaDraft>) {
    if (busy) return;
    simulate.reset();
    setDirty(true);
    setDraft((value) => ({ ...value, ...patch }));
  }
  function close() {
    if (busy) return;
    if (!dirty || !editable) return onClose();
    void confirm({
      type: 'warning',
      title: '放弃未保存的修改？',
      description: '当前公式草稿和试算用例的修改将丢失。',
      onConfirm: onClose,
    });
  }
  function insert(text: string) {
    const { start, end } = range.current;
    const expression = draft.expression.slice(0, start) + text + draft.expression.slice(end);
    update({ expression });
    range.current = { start: start + text.length, end: start + text.length };
  }
  const fields: EditField[] = [
    {
      type: 'text',
      dataIndex: 'number',
      label: '编码',
      disabled: !!item,
      placeholder: '小写字母开头，可含数字和下划线',
      rules: [
        { required: true, pattern: /^[a-z][a-z0-9_]{0,39}$/, message: '请输入 1 至 40 位有效编码' },
      ],
    },
    {
      type: 'text',
      dataIndex: 'name',
      label: '名称',
      rules: [{ required: true, whitespace: true, max: 80, message: '请填写名称，最多 80 个字符' }],
    },
    {
      type: 'select',
      dataIndex: 'returnType',
      label: '返回类型',
      options: typeOptions,
      rules: [{ required: true, message: '请选择返回类型' }],
    },
    {
      type: 'text',
      dataIndex: 'description',
      label: '说明',
      rules: [{ max: 500, message: '说明最多 500 个字符' }],
    },
  ];
  const dependencies = directFunctionKeys(draft.expression).map((key) => {
    const fn = functions.find((item) => item.key === key);
    return fn ? fn.name + '（' + key + '）' : key + '（未登记）';
  });
  const showExpression = !item || !!entry;
  return (
    <AppModal
      open
      width={880}
      title={
        (!item ? '新建公式' : next ? '创建新版' : editable ? '编辑公式' : '查看函数') +
        (showExpression ? ' · 第 ' + draft.revision + ' 版' : ' · ' + item?.name)
      }
      onCancel={close}
      closeDisabled={busy}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            {editable ? '取消' : '关闭'}
          </Button>
          {access.simulate && (
            <Button
              loading={simulate.isPending}
              disabled={busy}
              onClick={() =>
                simulate.mutate(
                  item && (!entry || entry.released) && !next
                    ? { key: item.key, tests: draft.tests }
                    : { draft },
                )
              }
            >
              试算
            </Button>
          )}
          {editable && (
            <Button
              type="primary"
              disabled={busy}
              loading={save.isPending}
              onClick={() => form.submit()}
            >
              保存草稿
            </Button>
          )}
        </>
      }
    >
      <Flex vertical gap={12} className="sm-app-modal-content">
        <Form
          form={form}
          className="sm-edit-form"
          layout="vertical"
          variant="underlined"
          initialValues={draft}
          onFinish={() => save.mutate(draft)}
          onValuesChange={(values: Partial<FormulaDraft>) =>
            update({
              ...values,
              ...(values.returnType
                ? { tests: draft.tests.map((test) => ({ ...test, expected: undefined })) }
                : {}),
            })
          }
        >
          <EditFormFields fields={fields} maxColumns={2} editable={!locked} />
        </Form>
        <ParameterTable draft={draft} update={update} disabled={locked} />
        {showExpression && (
          <>
            <Flex justify="space-between" align="center" gap={8}>
              <Typography.Text>表达式</Typography.Text>
              {editable && (
                <Flex align="center" gap={4} wrap>
                  {draft.parameters.map(
                    (parameter, index) =>
                      parameter.key && (
                        <Button
                          type="link"
                          key={index}
                          disabled={busy}
                          onClick={() => insert(parameter.key)}
                        >
                          {parameter.key}
                        </Button>
                      ),
                  )}
                  <Flex flex="0 1 224px">
                    <FunctionPicker
                      disabled={busy}
                      placeholder="插入函数"
                      functions={functions}
                      onChange={(fn) =>
                        insert(
                          fn.key +
                            '(' +
                            fn.parameters.map((parameter) => parameter.key).join(', ') +
                            ')',
                        )
                      }
                    />
                  </Flex>
                </Flex>
              )}
            </Flex>
            <Input.TextArea
              aria-label="表达式"
              disabled={locked}
              value={draft.expression}
              placeholder="例如 multiplyRound.v1(amount, 0.95, 2)"
              rows={3}
              maxLength={1024}
              onSelect={(event) => {
                const input = event.currentTarget;
                range.current = { start: input.selectionStart, end: input.selectionEnd };
              }}
              onChange={(event) => {
                const input = event.target;
                range.current = { start: input.selectionStart, end: input.selectionEnd };
                update({ expression: input.value });
              }}
            />
            {editable && (
              <Typography.Text type="secondary">
                使用参数编码、数字、布尔值、单引号包裹的文本或日期。可嵌套调用，插入后请核对参数。任一入参为空时返回空值。
              </Typography.Text>
            )}
            {dependencies.length > 0 && (
              <Typography.Text>调用函数 · {dependencies.join('、')}</Typography.Text>
            )}
            {previous && (
              <Typography.Text type="secondary">
                上一版 · {previous.definition.name}（
                {previous.definition.parameters
                  .map((param) => param.key + ' · ' + scalarLabel(param.type))
                  .join('、')}
                ） → {scalarLabel(previous.definition.returnType)}　{previous.definition.expression}
              </Typography.Text>
            )}
          </>
        )}
        <ExampleTable
          draft={draft}
          update={update}
          disabled={busy || (!access.simulate && !editable)}
          results={simulate.data}
        />
      </Flex>
    </AppModal>
  );
}
