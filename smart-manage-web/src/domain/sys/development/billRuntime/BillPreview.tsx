import { useEffect, useId, useMemo, useState } from 'react';
import { inspectRules } from './businessRules';
import { Button, Popover, Empty, Flex, Form, Segmented, Select } from 'antd';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { PageNotice } from '@/domain/common/component/PageNotice';
import { BillEventContext } from './billEventContext';
import { useBillFormHandlers } from './useBillFormHandlers';
import { EditSectionCollapse } from '@/domain/common/page/edit/EditSectionCollapse';
import '@/domain/common/page/pageLayout.css';
import { StandardBillStatus } from '@/domain/common/bill/billStatus';
import { billAttachmentSections, billSections } from './billSections';
import { commandsAt, commandLabel } from './commandButtons';
import BillTable from './BillTable';
import {
  billEditorDefinition,
  buildBillCommand,
  initialBillValues,
  isReference,
} from './billValues';
import { ruleReferenceExamples, sample, sampleReference } from './billSample';
import { ReferenceResolutionContext } from './referenceResolution';
import type { BillDefinition, BillEntity, BillRecord } from './types';

type Mode = 'add' | 'edit' | 'view' | 'list' | 'lookup';
interface Props {
  definition: BillDefinition;
  initialMode?: Mode;
}

// 列表投影使用当前表单的引用名称，预览不调用后端查询或真实单据命令。
function previewRow(
  definition: BillDefinition,
  values: Record<string, unknown>,
  source: BillRecord,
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
          selected.id === 'preview' && !selected.name ? sampleReference(field) : selected;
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

export default function BillPreview({ definition, initialMode = 'add' }: Props) {
  const [session, setSession] = useState({ key: 0, example: initialMode !== 'add' });
  if (!definition.entities[0]) return <Empty description="请先配置单头字段" />;
  return (
    <PreviewSession
      key={session.key}
      initialMode={initialMode}
      definition={definition}
      example={session.example}
      reset={(example) => setSession({ key: session.key + 1, example })}
    />
  );
}

function PreviewSession({
  definition: model,
  initialMode = 'add',
  example,
  reset,
}: Props & { example: boolean; reset: (example: boolean) => void }) {
  const [mode, setMode] = useState<Mode>(initialMode);
  const [width, setWidth] = useState('auto');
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
  const examples = useMemo(() => ruleReferenceExamples(definition), [definition]);
  const [trace, setTrace] = useState<string[]>([]);
  const id = useId();
  const feedback = useOperationFeedback();
  const editable = mode === 'add' || mode === 'edit';
  const previous = draft ?? (example ? exampleRecord : undefined);
  const formPlugins = useBillFormHandlers(definition, true, previous);
  const buttons = commandsAt(definition, 'edit');
  const local = buttons.find((command) => command.operation === 'validate');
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
        ...previewRow(definition, form.getFieldsValue(true), record),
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
          <Button type="text" onClick={() => reset(false)}>
            重置
          </Button>
          <Button type="text" onClick={() => reset(true)}>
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
          {editable &&
            buttons
              .filter((command) => command.operation !== 'validate')
              .map((command) => (
                <Button
                  key={command.id}
                  onClick={() => feedback.info('预览中不会执行“' + command.name + '”')}
                >
                  {commandLabel(command)}
                </Button>
              ))}
          {editable && (
            <Button
              htmlType="submit"
              form={id}
              disabled={Boolean(formPlugins.notice)}
              onClick={(event) => {
                if (
                  local &&
                  !formPlugins.notify({ event: 'form.buttonClick', operation: 'validate' })
                )
                  event.preventDefault();
              }}
            >
              {commandLabel(local) ?? '校验表单'}
            </Button>
          )}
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
            <BillTable
              definition={definition}
              lookup={mode === 'lookup'}
              preview={record}
              onPreviewAction={(action) => {
                if (action === 'refresh')
                  setRecord(previewRow(definition, form.getFieldsValue(true), record));
                else switchMode(action === 'save' ? 'add' : 'view');
              }}
            />
          )}
          <div hidden={mode === 'list' || mode === 'lookup'}>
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
                    const report = inspectRules(
                      definition,
                      form.getFieldsValue(true),
                      definition.operations.includes('submit'),
                      'preview',
                    );
                    setTrace(report.trace);
                    if (report.issue) {
                      const { path, message } = report.issue;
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
                    items={sections.map((section) => ({
                      key: section.key,
                      label: section.label,
                      collapsible: section.collapsible,
                      forceRender: section.defaultCollapsed,
                      children: section.content(editable),
                    }))}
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
