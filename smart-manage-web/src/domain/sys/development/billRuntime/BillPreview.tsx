import { useEffect, useId, useMemo, useState } from 'react';
import { inspectRules } from './businessRules';
import { Button, Popover, Empty, Flex, Form, Segmented, Select } from 'antd';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { PageNotice } from '@/domain/common/component/PageNotice';
import { BillEventContext } from './billEventContext';
import { useBillFormHandlers } from './useBillFormHandlers';
import { EditSectionCollapse } from '@/domain/common/page/edit/EditSectionCollapse';
import { editSectionItem } from '@/domain/common/page/edit/editPageSection';
import '@/domain/common/page/pageLayout.css';
import { StandardBillStatus } from '@/domain/common/bill/billStatus';
import { billAttachmentSections, billSections } from './billSections';
import { BillCommandBar } from './BillCommandBar';
import { commandLabel } from './commandButtons';
import { commandNames, editCommands } from './commandModel';
import BillTable from './BillTable';
import {
  billEditorDefinition,
  buildBillCommand,
  initialBillValues,
  isReference,
} from './billValues';
import { previewSelections, ruleReferenceExamples, sample } from './billSample';
import { ReferenceResolutionContext } from './referenceResolution';
import type { BillDefinition, BillEntity, BillRecord } from './types';

type Mode = 'add' | 'edit' | 'view' | 'list' | 'lookup';
interface Props {
  definition: BillDefinition;
  initialMode?: Mode;
  onExit?: () => void;
}

// 列表投影使用当前表单的引用名称，预览不调用后端查询或真实单据命令。
function previewRow(
  definition: BillDefinition,
  values: Record<string, unknown>,
  source: BillRecord,
  examples: ReturnType<typeof ruleReferenceExamples>,
): BillRecord {
  const command = buildBillCommand(
    definition,
    { objectKey: definition.objectKey, publishedVersion: 0, expectedOrgId: 'preview' },
    values,
  );
  function referenceLabels(entity: BillEntity, row?: Record<string, unknown>) {
    const labels: Record<string, string> = {};
    for (const field of entity.fields.filter(isReference)) {
      const value = row?.[field.key];
      for (const selected of Array.isArray(value) ? value : [value]) {
        if (!selected?.id) continue;
        // 多选复制只传 ID，预览列表与选择控件都按目标字段的展示设置解析示例。
        const item =
          examples.get(field.id)?.find((option) => option.id === selected.id) ?? selected;
        const key = field.key + (Array.isArray(value) ? '.' + item.id : '');
        labels[key] = labels[key + '.name'] = String(item.name ?? item.id);
        labels[key + '.number'] = String(item.number ?? '');
        for (const property of field.objectRef?.properties ?? []) {
          const text = item.properties?.[property.id];
          if (text != null) labels[key + '.' + property.id] = String(text);
        }
      }
    }
    return labels;
  }
  const entries = values.entries as Record<string, { values: Record<string, unknown> }[]>;
  for (const entity of definition.entities.slice(1)) {
    command.entries[entity.key]?.forEach((row, index) => {
      row.labels = referenceLabels(entity, entries[entity.key]?.[index]?.values);
    });
  }
  return {
    ...source,
    bizDate: command.bizDate,
    number: command.number || source.number,
    values: command.values,
    entries: command.entries,
    labels: referenceLabels(definition.entities[0]!, values.values as Record<string, unknown>),
  };
}

export default function BillPreview({ definition, initialMode = 'add', onExit }: Props) {
  const [session, setSession] = useState<{ key: number; width: string; sampleMode?: Mode }>({
    key: 0,
    width: 'auto',
  });
  if (!definition.entities[0]) return <Empty description="请先配置单头字段" />;
  return (
    <PreviewSession
      key={session.key}
      initialMode={session.sampleMode ?? initialMode}
      initialWidth={session.width}
      onExit={onExit}
      definition={definition}
      example={!!session.sampleMode || initialMode !== 'add'}
      restart={(width, sampleMode) => setSession({ key: session.key + 1, width, sampleMode })}
    />
  );
}

function PreviewSession({
  definition: model,
  initialMode = 'add',
  initialWidth,
  onExit,
  example,
  restart,
}: Props & {
  initialWidth: string;
  example: boolean;
  restart: (width: string, sampleMode?: Mode) => void;
}) {
  const [mode, setMode] = useState<Mode>(initialMode);
  const [width, setWidth] = useState(initialWidth);
  const [today] = useState(() => beijingNow().format(DATE_FORMAT));
  const [exampleRecord] = useState(() => sample(model, today));
  const [record, setRecord] = useState(exampleRecord);
  // 冻结的是模拟草稿，列表和只读只切换展示方式，不能重放新增插件或替换已冻结的空值。
  const [draft, setDraft] = useState<BillRecord | undefined>(() =>
    initialMode === 'edit' && model.sourceLockedFields?.length
      ? { ...exampleRecord, lockedFields: model.sourceLockedFields }
      : undefined,
  );
  const definition = useMemo(
    () => billEditorDefinition(model, draft?.lockedFields),
    [model, draft],
  );
  const [initial] = useState(() => ({
    ...initialBillValues(definition, today, example ? exampleRecord : undefined),
    number: example || definition.numbering ? exampleRecord.number : undefined,
  }));
  const [form] = Form.useForm();
  const examples = useMemo(() => ruleReferenceExamples(definition, today), [definition, today]);
  const [trace, setTrace] = useState<string[]>([]);
  const id = useId();
  const feedback = useOperationFeedback();
  const editable = mode === 'add' || mode === 'edit';
  const previous = draft ?? (example ? exampleRecord : undefined);
  const formPlugins = useBillFormHandlers(definition, true, previous);
  const buttons = editCommands(definition);
  const local = buttons.find((item) => item.operation === 'validate')?.command;
  const sections = billSections(
    definition,
    mode === 'add'
      ? undefined
      : mode === 'view'
        ? StandardBillStatus.SUBMITTED
        : StandardBillStatus.SAVED,
    undefined,
    undefined,
    undefined,
    { record: mode === 'add' ? undefined : record },
  );
  sections.push(...billAttachmentSections(definition, { preview: true }));
  const [active, setActive] = useState(() =>
    sections.filter((section) => !section.defaultCollapsed).map((section) => section.key),
  );
  const { init } = formPlugins;
  useEffect(() => init(form), [form, init]);
  function switchMode(next: Mode) {
    if (next === 'add') setDraft(undefined);
    const freeze = next === 'edit' && !draft && model.sourceLockedFields?.length;
    if (next === 'list' || next === 'lookup' || freeze) {
      const row = {
        ...previewRow(definition, form.getFieldsValue(true), record, examples),
        billStatus: mode === 'view' ? StandardBillStatus.SUBMITTED : StandardBillStatus.SAVED,
      };
      setRecord(row);
      if (freeze) setDraft({ ...row, lockedFields: model.sourceLockedFields });
    }
    if (definition.masterData) {
      // 已保存资料的编码不可编辑。从空白新增页切入时补示例编码，保留用户手填的有效值。
      if ((next === 'edit' || next === 'view') && !form.getFieldValue('number')?.trim())
        form.setFieldValue('number', record.number);
    } else if (next !== 'list')
      form.setFieldValue(
        'number',
        next === 'add' && !definition.numbering ? undefined : record.number,
      );
    setMode(next);
  }
  // 未配置校验入口时仍可从预览工具区试验规则，避免将辅助命令混入设计的操作栏。
  const validationButton = (
    <Button
      key="validate"
      htmlType="submit"
      form={id}
      disabled={Boolean(formPlugins.notice)}
      onClick={(event) => {
        if (local && !formPlugins.notify({ event: 'form.buttonClick', operation: 'validate' }))
          event.preventDefault();
      }}
    >
      {commandLabel(local) ?? commandNames.validate}
    </Button>
  );
  return (
    <div className="sm-bill-preview">
      <Flex justify="space-between" align="center" wrap gap={8}>
        <Segmented<Mode>
          value={mode}
          onChange={switchMode}
          options={[
            { value: 'add', label: '新增' },
            { value: 'edit', label: '编辑' },
            { value: 'view', label: '只读' },
            { value: 'list', label: '列表' },
            ...(definition.masterData ? [{ value: 'lookup' as const, label: '选择' }] : []),
          ]}
        />
        <Flex gap={8} align="center" wrap>
          <Select
            aria-label="预览宽度"
            variant="underlined"
            value={width}
            onChange={setWidth}
            options={[
              { value: 'auto', label: '自适应宽度' },
              ...[1280, 960, 720, 480].map((size) => ({
                value: String(size),
                label: size + ' px',
              })),
            ]}
          />
          {/* 重置回到入口，载入示例留在当前界面。替换测试单据不改变正在核对的宽度。 */}
          <Button type="text" onClick={() => restart(width)}>
            重置
          </Button>
          <Button type="text" onClick={() => restart(width, mode)}>
            载入示例
          </Button>
          {trace.length > 0 && (
            <Popover
              title="最近一次校验"
              trigger="click"
              content={
                <div className="sm-bill-rule-trace">
                  {trace.map((line, index) => (
                    <div key={index}>{line}</div>
                  ))}
                </div>
              }
            >
              <Button type="link">规则明细</Button>
            </Popover>
          )}
          {editable && !local && validationButton}
        </Flex>
      </Flex>
      <PageNotice notice={formPlugins.notice} />
      <div className="sm-bill-preview-scroll">
        <div
          className="sm-bill-preview-body"
          data-width={width}
          data-mode={mode === 'lookup' ? 'list' : mode}
        >
          {(mode === 'list' || mode === 'lookup') && (
            <ReferenceResolutionContext.Provider value={{ examples }}>
              <BillTable
                definition={definition}
                lookup={mode === 'lookup'}
                preview={record}
                onPreviewAction={(action) => {
                  if (action === 'refresh')
                    setRecord(previewRow(definition, form.getFieldsValue(true), record, examples));
                  else switchMode(action === 'save' ? 'add' : 'view');
                }}
              />
            </ReferenceResolutionContext.Provider>
          )}
          <div hidden={mode === 'list' || mode === 'lookup'}>
            {(editable || (mode === 'view' && onExit)) && (
              <BillCommandBar>
                {buttons.map((item) => {
                  if (item.operation === 'exit')
                    return onExit ? (
                      <Button key={item.key} type="primary" onClick={onExit}>
                        {item.name}
                      </Button>
                    ) : null;
                  if (!editable) return null;
                  if (item.operation === 'validate') return validationButton;
                  return (
                    <Button
                      key={item.key}
                      type="primary"
                      onClick={() => feedback.info('预览中不会执行“' + item.name + '”')}
                    >
                      {commandLabel(item.command) ?? item.name}
                    </Button>
                  );
                })}
              </BillCommandBar>
            )}
            <BillEventContext.Provider value={formPlugins.notify}>
              <ReferenceResolutionContext.Provider
                value={{ apply: formPlugins.applyReferenceDefaults, examples }}
              >
                <Form
                  form={form}
                  name={'preview-' + id}
                  id={id}
                  onFinish={() => {
                    if (formPlugins.notice) return;
                    const values = form.getFieldsValue(true);
                    const references = previewSelections(definition, values, examples);
                    const report = inspectRules(
                      definition,
                      values,
                      definition.operations.includes('submit'),
                      'preview',
                    );
                    setTrace([...references.trace, ...report.trace]);
                    const issue = references.issue ?? report.issue;
                    if (issue) {
                      const { path, message } = issue;
                      setActive(sections.map((section) => section.key));
                      form.setFields([{ name: path, errors: [message] }]);
                      form.scrollToField(path, { focus: true });
                      feedback.warning(message);
                      return;
                    }
                    if (local) {
                      if (
                        !formPlugins.notify({
                          event: 'form.beforeOperation',
                          operation: 'validate',
                        })
                      )
                        return;
                      formPlugins.notify({ event: 'form.afterOperation', operation: 'validate' });
                    }
                    if (report.incomplete)
                      feedback.warning('部分规则需要引用数据或服务端计算，请查看规则明细');
                    else feedback.success('表单校验通过');
                  }}
                  onFinishFailed={({ errorFields }) => {
                    setTrace(
                      previewSelections(definition, form.getFieldsValue(true), examples).trace,
                    );
                    setActive(sections.map((section) => section.key));
                    feedback.warning(errorFields[0]?.errors[0] ?? '请检查表单');
                  }}
                  scrollToFirstError={{ focus: true }}
                  className={editable ? 'sm-edit-form' : 'sm-edit-form sm-edit-form--view'}
                  layout="vertical"
                  variant="underlined"
                  disabled={!editable}
                  initialValues={initial}
                  onValuesChange={(changed) => formPlugins.change(changed, form)}
                >
                  <EditSectionCollapse
                    activeKeys={active}
                    onActiveKeysChange={setActive}
                    items={sections.map((section) => editSectionItem(section, editable))}
                  />
                </Form>
              </ReferenceResolutionContext.Provider>
            </BillEventContext.Provider>
          </div>
        </div>
      </div>
    </div>
  );
}
