import { useState } from 'react';
import { useOutputRead } from '../delivery/useOutputRead';
import { useQuery } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Flex,
  Input,
  InputNumber,
  Checkbox,
  Select,
  Table,
  Tag,
  Typography,
} from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { appWorkspaceApi } from '../appWorkspace/api';
import type { WorkspaceAccess } from '../appWorkspace/useWorkspaceAccess';
import type { ReportCatalog, ReportColumn } from '../report/types';
import { printApi, type PrintDesign, type PrintTemplate } from './api';
import { PdfPreview } from './PrintAction';
import { CodeFields, CodePreview, LogoField } from './PrintGraphics';
import { logoHint, logoUrl, readLogo, verifyGraphics } from './graphics';
import './print.css';
import OutputDesignFiles from '../delivery/OutputDesignFiles';
import DraftRecovery from '../delivery/DraftRecovery';

type Props = {
  application: string;
  access: WorkspaceAccess['reports'];
  onClose: () => void;
  target?: { key: string; publishedVersion?: number; managed?: boolean };
};

function blank(application: string): PrintDesign {
  return {
    version: 0,
    publishedVersion: 0,
    changed: false,
    definition: {
      key: application + '.',
      name: '',
      sourceKey: '',
      sourceVersion: 0,
      purpose: 'BILL',
      enabled: true,
      preferred: false,
      paper: 'A4',
      landscape: false,
      margin: 12,
      fontSize: 10,
      rowHeight: 24,
      title: '',
      footer: '',
      watermark: '',
      repeatHeader: true,
      pagePerBill: true,
      pagePerGroup: false,
      hideEmpty: true,
      subtotal: true,
      head: [],
      columns: [],
      children: [],
    },
  };
}

export default function PrintTemplates({ application, access, onClose, target }: Props) {
  const [design, setDesign] = useState<PrintDesign>();
  const templates = useQuery({
    queryKey: target
      ? ['printTemplates', application, target.key]
      : ['printTemplates', application],
    queryFn: async ({ signal }) =>
      target
        ? [await printApi.compare(application, target.key, signal)]
        : printApi.list(application, signal),
    enabled: access.print && access.catalog,
    gcTime: 0,
    retry: false,
    meta: { errorPresentation: 'local-initial' },
  });
  const sources = useQuery({
    queryKey: ['printSources', application],
    queryFn: ({ signal }) => appWorkspaceApi.reportCatalog(application, signal),
    enabled: access.print && access.catalog,
    gcTime: 0,
    retry: false,
    meta: { errorPresentation: 'local-initial' },
  });
  if (!access.catalog || !access.print) return null;
  const selected = target ? templates.data?.[0] : design;
  const moved =
    target?.publishedVersion !== undefined &&
    !!selected &&
    selected.publishedVersion !== target.publishedVersion;
  if (selected && sources.data && !moved && (!target || !templates.error))
    return (
      <Editor
        key={selected.definition.key}
        initial={selected}
        managed={!!target?.managed}
        catalog={sources.data}
        access={access}
        close={target ? onClose : () => setDesign(undefined)}
        refresh={() => void templates.refetch()}
      />
    );
  const error = templates.error ?? sources.error;
  let notice;
  if (moved) {
    notice = <Alert showIcon type="warning" title="打印模板已换版，请返回原任务重新核对" />;
  } else if (error) {
    notice = (
      <RequestErrorState
        error={error}
        onRetry={() => {
          void templates.refetch();
          void sources.refetch();
        }}
      />
    );
  }
  return (
    <AppModal
      open
      title="打印模板"
      width={1090}
      onCancel={onClose}
      footer={<Button onClick={onClose}>关闭</Button>}
      headerExtra={
        !target &&
        access.savePrint && (
          <Button
            type="primary"
            disabled={!sources.data || !!error}
            onClick={() => setDesign(blank(application))}
          >
            新建模板
          </Button>
        )
      }
    >
      {notice ?? (
        <Table<PrintDesign>
          loading={templates.isFetching || sources.isFetching}
          size="small"
          rowKey={(item) => item.definition.key}
          dataSource={templates.data}
          scroll={{ x: 960 }}
          pagination={{ pageSize: 12, hideOnSinglePage: true, showSizeChanger: false }}
          columns={[
            { title: '编码', render: (_, item) => item.definition.key.split('.')[2] },
            {
              title: '名称',
              render: (_, item) => (
                <Button type="link" size="small" onClick={() => setDesign(item)}>
                  {item.definition.name}
                </Button>
              ),
            },
            {
              title: '绑定对象',
              render: (_, item) =>
                item.definition.sourceKey + ' · V' + item.definition.sourceVersion,
            },
            {
              title: '用途',
              render: (_, item) => (item.definition.purpose === 'BILL' ? '单据' : '报表'),
            },
            { title: '默认', render: (_, item) => (item.definition.preferred ? '是' : '—') },
            { title: '启停', render: (_, item) => (item.definition.enabled ? '启用' : '停用') },
            {
              title: '发布版本',
              render: (_, item) => (
                <>
                  {item.publishedVersion ? 'V' + item.publishedVersion : '未发布'}{' '}
                  {item.changed && <Tag>有草稿</Tag>}
                </>
              ),
            },
          ]}
        />
      )}
    </AppModal>
  );
}

function Editor({
  initial,
  managed,
  catalog,
  access,
  close,
  refresh,
}: {
  initial: PrintDesign;
  managed: boolean;
  catalog: ReportCatalog;
  access: Props['access'];
  close: () => void;
  refresh: () => void;
}) {
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const [saved, setSaved] = useState(initial);
  const [model, setModel] = useState(initial.definition);
  const [restored, setRestored] = useState<PrintTemplate>();
  const restoring = !!restored && restored === model;
  const [past, setPast] = useState<PrintTemplate[]>([]);
  const [future, setFuture] = useState<PrintTemplate[]>([]);
  const [submitting, setSubmitting] = useState(false);
  const [pendingLogo, setPendingLogo] = useState<File>();
  const [pendingImport, setPendingImport] = useState<File>();
  const busy = submitting || !!pendingLogo || !!pendingImport;
  const [preview, setPreview] = useState<Blob>();
  const [zoom, setZoom] = useState(75);
  const [activeColumn, setActiveColumn] = useState<string>();
  const dirty = JSON.stringify(model) !== JSON.stringify(saved.definition);
  const locked = busy || !access.savePrint;
  const source = catalog.sources.find((item) => item.objectKey === model.sourceKey);
  const report = model.purpose === 'REPORT';
  const available = report
    ? catalog.reports.map((item) => ({ ...item, key: item.reportKey }))
    : catalog.sources
        .filter((item) => !item.code)
        .map((item) => ({ ...item, key: item.objectKey }));
  const version = available.find((item) => item.key === model.sourceKey)?.version;
  const stale = !!model.sourceKey && version !== model.sourceVersion;
  const entries = source?.entries ?? [];
  const main = entries.find((item) => item.id && item.id === model.entryId);
  const sub = entries.find((item) => item.id && item.id === model.childId);
  const head = entries.find((item) => !item.id)?.fields ?? [];
  const application = model.key.split('.').slice(0, 2).join('.');
  const column = [...(main?.fields ?? []), ...(sub?.fields ?? [])].find(
    (item) =>
      item.id === activeColumn &&
      (model.columns.includes(item.id) || model.children.includes(item.id)),
  );
  // 读图期间同时锁定表单、历史操作和保存。异步结果只合入仍在编辑的最新版本。
  useOutputRead(
    pendingLogo,
    readLogo,
    (png) => {
      if (access.savePrint) apply({ logoPng: png });
    },
    () => setPendingLogo(undefined),
    logoHint,
  );
  function update(patch: Partial<PrintTemplate>) {
    if (!locked) apply(patch);
  }
  function apply(patch: Partial<PrintTemplate>) {
    setPast((items) => [...items.slice(-49), model]);
    setFuture([]);
    const next = { ...model, ...patch };
    // 移除单头字段时同时解除编码引用，不保留隐藏绑定。
    for (const key of ['barcodeField', 'qrField'] as const) {
      const field = next[key];
      if (
        field &&
        (next.purpose === 'REPORT' || (field !== '$number' && !next.head.includes(field)))
      )
        delete next[key];
    }
    const allowed = new Set([...next.columns, ...next.children]);
    if (next.widths)
      next.widths = Object.fromEntries(
        Object.entries(next.widths).filter(([key]) => allowed.has(key)),
      );
    setModel(next);
  }
  function bind(key: string) {
    const selected = available.find((item) => item.key === key);
    const bill = catalog.sources.find((item) => item.objectKey === key);
    const first = bill?.entries?.find((item) => item.id && !item.parentEntryId);
    const child = first && bill?.entries?.find((item) => item.parentEntryId === first.id);
    update({
      sourceKey: key,
      barcodeField: undefined,
      qrField: undefined,
      sourceVersion: selected?.version ?? 0,
      title: selected?.name ?? '',
      head:
        bill?.entries
          ?.find((item) => !item.id)
          ?.fields.slice(0, 4)
          .map((field) => field.id) ?? [],
      entryId: first?.id,
      columns: first?.fields.slice(0, 6).map((field) => field.id) ?? [],
      childId: child?.id,
      children: child?.fields.slice(0, 6).map((field) => field.id) ?? [],
    });
  }
  function exit() {
    if (busy) return;
    if (!dirty) return close();
    void confirm({
      type: 'destructive',
      title: '放弃打印模板修改',
      description: '未保存的版式将丢失，确定关闭？',
      confirmText: '放弃修改',
      onConfirm: async () => close(),
    });
  }
  async function run(action: 'save' | 'publish' | 'preview') {
    if (!model.name.trim() || !model.sourceKey || !model.key.split('.')[2])
      return feedback.warning('请填写模板编码、名称及绑定对象');
    if (stale && !(restoring && action === 'save'))
      return feedback.warning('来源版本变化，请核对绑定');
    setSubmitting(true);
    try {
      if (action === 'preview') {
        setPreview(await printApi.preview({ version: saved.version, definition: model }));
        return;
      }
      const next =
        action === 'save'
          ? await printApi.save({
              version: saved.version,
              definition: model,
              ...(restoring ? { restoreVersion: saved.publishedVersion } : {}),
            })
          : await printApi.publish(saved);
      setSaved(next);
      setRestored(undefined);
      setModel(next.definition);
      setPast([]);
      setFuture([]);
      refresh();
      feedback.success(action === 'save' ? '已保存打印模板' : '已发布打印模板');
    } catch (error) {
      feedback.fromError(error, '打印模板操作失败');
    } finally {
      setSubmitting(false);
    }
  }
  function fields(title: string, key: 'head' | 'columns' | 'children', items: ReportColumn[]) {
    return (
      <label>
        {title}
        <Select
          mode="multiple"
          maxTagCount="responsive"
          aria-label={title}
          value={model[key]}
          options={items.map((item) => ({ value: item.id, label: item.name }))}
          onChange={(values) => update({ [key]: values })}
        />
      </label>
    );
  }
  function moveColumn(ids: string[], from: string, index: number) {
    if (locked || !ids.includes(from) || index < 0 || index >= ids.length) return;
    const next = ids.filter((item) => item !== from);
    next.splice(index, 0, from);
    update(ids === model.columns ? { columns: next } : { children: next });
    setActiveColumn(from);
  }
  function table(items: ReportColumn[], ids: string[]) {
    if (!ids.length) return null;
    const total = ids.reduce((sum, id) => sum + (model.widths?.[id] ?? 1), 0);
    return (
      <table data-row-height={model.rowHeight}>
        <thead>
          <tr>
            {ids.map((id, index) => (
              <th
                key={id}
                data-width={(100 * (model.widths?.[id] ?? 1)) / total}
                data-selected={activeColumn === id}
                draggable={!locked}
                onDragStart={(event) => event.dataTransfer.setData('text/plain', id)}
                onDragOver={(event) => event.preventDefault()}
                onDrop={(event) => {
                  event.preventDefault();
                  moveColumn(ids, event.dataTransfer.getData('text/plain'), index);
                }}
              >
                <button type="button" onClick={() => setActiveColumn(id)}>
                  {items.find((field) => field.id === id)?.name ?? '字段失效'}
                </button>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          <tr>
            {ids.map((id) => (
              <td key={id}>示例</td>
            ))}
          </tr>
        </tbody>
      </table>
    );
  }
  return (
    <>
      <AppModal
        open
        width={1340}
        title={'打印模板 · ' + (model.name || '未命名')}
        onCancel={exit}
        closeDisabled={busy}
        footer={
          <Button onClick={exit} disabled={busy}>
            关闭
          </Button>
        }
        headerExtra={
          <Flex gap="small" wrap align="center">
            <Typography.Text type="secondary">
              {saved.publishedVersion ? 'V' + saved.publishedVersion : '未发布'}{' '}
              {dirty ? ' · 未保存' : saved.changed ? ' · 草稿' : ''}
            </Typography.Text>
            {pendingLogo && <Button onClick={() => setPendingLogo(undefined)}>取消读图</Button>}
            <OutputDesignFiles
              pending={pendingImport}
              onSelect={setPendingImport}
              kind="print"
              verifyExport={async (signal) => {
                if (!saved.version) {
                  await printApi.list(application, signal);
                  return true;
                }
                const current = await printApi.compare(application, saved.definition.key, signal);
                return (
                  current.version === saved.version &&
                  current.publishedVersion === saved.publishedVersion
                );
              }}
              application={application}
              model={model}
              disabled={busy}
              canImport={access.savePrint && !saved.version && !dirty}
              onLoad={(definition) => {
                verifyGraphics(definition);
                apply({
                  barcodeField: undefined,
                  qrField: undefined,
                  logoPng: undefined,
                  ...definition,
                });
              }}
            />
            <Button
              disabled={locked || !past.length}
              onClick={() => {
                setFuture([model, ...future]);
                setModel(past.at(-1)!);
                setPast(past.slice(0, -1));
              }}
            >
              撤销
            </Button>
            <Button
              disabled={locked || !future.length}
              onClick={() => {
                setPast([...past, model]);
                setModel(future[0]!);
                setFuture(future.slice(1));
              }}
            >
              重做
            </Button>
            <Button disabled={busy} onClick={() => void run('preview')}>
              校验并预览
            </Button>
            {access.savePrint && (
              <Button disabled={!dirty || busy} onClick={() => void run('save')}>
                保存
              </Button>
            )}
            {access.publishPrint && !managed && (
              <Button
                type="primary"
                disabled={dirty || !saved.changed || busy}
                onClick={() => void run('publish')}
              >
                发布
              </Button>
            )}
          </Flex>
        }
      >
        {saved.changed && saved.publishedVersion > 0 && (
          <DraftRecovery<PrintTemplate>
            saved={saved}
            disabled={busy}
            dirty={dirty}
            read={(signal) => printApi.compare(application, saved.definition.key, signal)}
            backup={{
              name: saved.definition.key + '.print.json',
              content: (definition) => ({ version: 0, definition }),
            }}
            restore={
              access.savePrint
                ? (definition) => {
                    setPast((items) => [...items.slice(-49), model]);
                    setFuture([]);
                    setRestored(definition);
                    setModel(definition);
                    setActiveColumn(undefined);
                  }
                : undefined
            }
          />
        )}
        {stale && (
          <Alert
            type="warning"
            showIcon
            title="来源已换版，请重新核对字段绑定"
            action={
              version && (
                <Button disabled={locked} onClick={() => update({ sourceVersion: version })}>
                  更新到 V{version}
                </Button>
              )
            }
          />
        )}
        <div className="sm-print-layout">
          <fieldset disabled={locked}>
            <legend>数据源</legend>
            <label>
              模板编码
              <Input
                aria-label="模板编码"
                disabled={!!saved.version || locked}
                value={model.key.split('.')[2]}
                maxLength={30}
                onChange={(event) => update({ key: application + '.' + event.target.value })}
              />
            </label>
            <label>
              模板名称
              <Input
                aria-label="模板名称"
                value={model.name}
                maxLength={60}
                onChange={(event) => update({ name: event.target.value })}
              />
            </label>
            <label>
              用途
              <Select
                aria-label="用途"
                disabled={!!saved.version || locked}
                value={model.purpose}
                options={[
                  { value: 'BILL', label: '已保存单据' },
                  { value: 'REPORT', label: '报表查询' },
                ]}
                onChange={(purpose) =>
                  update({
                    purpose,
                    sourceKey: '',
                    sourceVersion: 0,
                    head: [],
                    entryId: null,
                    columns: [],
                    childId: null,
                    children: [],
                  })
                }
              />
            </label>
            <label>
              绑定对象
              <Select
                aria-label="绑定对象"
                disabled={!!saved.version || locked}
                placeholder="选择来源"
                value={model.sourceKey || undefined}
                options={available.map((item) => ({
                  value: item.key,
                  label: item.name + ' · V' + item.version,
                }))}
                onChange={bind}
              />
            </label>
            {source && (
              <>
                {fields('单头字段', 'head', head)}
                <CodeFields head={head} model={model} locked={locked} update={update} />
                <label>
                  明细表
                  <Select
                    allowClear
                    aria-label="明细表"
                    value={model.entryId}
                    options={entries
                      .filter((item) => item.id && !item.parentEntryId)
                      .map((item) => ({ value: item.id!, label: item.name }))}
                    onChange={(entryId) =>
                      update({ entryId, columns: [], childId: null, children: [] })
                    }
                  />
                </label>
                {main && fields('明细列', 'columns', main.fields)}
                {main && (
                  <label>
                    子表
                    <Select
                      allowClear
                      aria-label="子表"
                      value={model.childId}
                      options={entries
                        .filter((item) => item.parentEntryId === main.id)
                        .map((item) => ({ value: item.id!, label: item.name }))}
                      onChange={(childId) => update({ childId, children: [] })}
                    />
                  </label>
                )}
                {sub && fields('子表列', 'children', sub.fields)}
              </>
            )}
            <Checkbox
              checked={model.enabled}
              onChange={(event) =>
                update({
                  enabled: event.target.checked,
                  preferred: event.target.checked && model.preferred,
                })
              }
            >
              启用
            </Checkbox>
            <Checkbox
              checked={model.preferred}
              disabled={!model.enabled || locked}
              onChange={(event) => update({ preferred: event.target.checked })}
            >
              默认模板
            </Checkbox>
          </fieldset>
          <div className="sm-print-canvas">
            <Flex gap="small" align="center" justify="space-between">
              <Typography.Text type="secondary">布局示意 · 以 PDF 预览为准</Typography.Text>
              <Select
                aria-label="缩放"
                value={zoom}
                options={[50, 75, 100, 125].map((value) => ({ value, label: value + '%' }))}
                onChange={setZoom}
              />
            </Flex>
            <section
              data-paper={model.paper}
              data-horizontal={model.landscape}
              data-zoom={zoom}
              data-margin={model.margin}
              data-size={model.fontSize}
            >
              <Flex align="center" justify="space-between" gap="small">
                <strong>{model.title || model.name || '打印标题'}</strong>
                {model.logoPng && (
                  <img className="sm-print-logo" alt="页眉标识" src={logoUrl(model.logoPng)} />
                )}
              </Flex>
              {model.watermark && <i>{model.watermark}</i>}
              <hr />
              {report ? (
                <p>报表输出列 · 全部查询结果</p>
              ) : (
                <>
                  <p>单据编号　业务日期</p>
                  <CodePreview model={model} head={head} />
                  {model.head.map((id) => (
                    <p key={id}>{head.find((item) => item.id === id)?.name ?? '字段失效'}　示例</p>
                  ))}
                  {main && table(main.fields, model.columns)}
                  {sub && <div className="sm-print-child">{table(sub.fields, model.children)}</div>}
                </>
              )}
              <footer>{model.footer}　 第 1 页</footer>
            </section>
          </div>
          <fieldset disabled={locked}>
            <legend>纸张与分页</legend>
            <LogoField
              model={model}
              locked={locked}
              update={update}
              reading={!!pendingLogo}
              onSelect={setPendingLogo}
            />
            {column && (
              <>
                <label>
                  {column.name} · 列宽份数
                  <InputNumber
                    aria-label="列宽份数"
                    min={1}
                    max={12}
                    precision={0}
                    value={model.widths?.[column.id] ?? 1}
                    onChange={(value) => {
                      if (value) update({ widths: { ...model.widths, [column.id]: value } });
                    }}
                  />
                </label>
                <Flex gap="small">
                  {[-1, 1].map((delta) => {
                    const ids = model.columns.includes(column.id) ? model.columns : model.children;
                    const index = ids.indexOf(column.id) + delta;
                    return (
                      <Button
                        key={delta}
                        disabled={locked || index < 0 || index >= ids.length}
                        onClick={() => moveColumn(ids, column.id, index)}
                      >
                        {delta < 0 ? '左移' : '右移'}
                      </Button>
                    );
                  })}
                </Flex>
              </>
            )}
            <label>
              纸张
              <Select
                aria-label="纸张"
                value={model.paper}
                options={['A4', 'A5'].map((value) => ({ value, label: value }))}
                onChange={(paper) => update({ paper })}
              />
            </label>
            <label>
              标题
              <Input
                aria-label="标题"
                disabled={locked}
                maxLength={80}
                value={model.title}
                onChange={(event) => update({ title: event.target.value })}
              />
            </label>
            <label>
              页脚
              <Input
                aria-label="页脚"
                maxLength={100}
                value={model.footer}
                onChange={(event) => update({ footer: event.target.value })}
              />
            </label>
            <label>
              水印
              <Input
                aria-label="水印"
                maxLength={40}
                value={model.watermark}
                onChange={(event) => update({ watermark: event.target.value })}
              />
            </label>
            {(
              [
                { key: 'margin', name: '边距（毫米）', min: 6, max: 35 },
                { key: 'fontSize', name: '字号（磅）', min: 8, max: 16 },
                { key: 'rowHeight', name: '行高（磅）', min: 12, max: 60 },
              ] as const
            ).map((item) => (
              <label key={item.key}>
                {item.name}
                <InputNumber
                  aria-label={item.name}
                  value={model[item.key]}
                  min={item.min}
                  max={item.max}
                  precision={0}
                  onChange={(value) => {
                    if (value) update({ [item.key]: value });
                  }}
                />
              </label>
            ))}
            {(
              [
                { key: 'landscape', name: '横向纸张' },
                { key: 'repeatHeader', name: '重复表头' },
                { key: 'pagePerBill', name: '每单另起一页' },
                { key: 'pagePerGroup', name: '分组换页' },
                { key: 'hideEmpty', name: '隐藏空子表' },
                { key: 'subtotal', name: report ? '分组小计' : '明细行数合计' },
              ] as const
            ).map((item) => (
              <Checkbox
                key={item.key}
                checked={model[item.key]}
                onChange={(event) => update({ [item.key]: event.target.checked })}
              >
                {item.name}
              </Checkbox>
            ))}
          </fieldset>
        </div>
      </AppModal>
      {preview && <PdfPreview blob={preview} onClose={() => setPreview(undefined)} />}
    </>
  );
}
