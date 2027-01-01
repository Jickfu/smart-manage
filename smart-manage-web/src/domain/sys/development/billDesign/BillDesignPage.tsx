import { useEffect, useEffectEvent, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Dropdown, Empty, Segmented, Select, Space } from 'antd';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { useBeforeCloseGuard } from '@/domain/common/page/tab/useBeforeCloseGuard';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { PermissionActions } from '@/domain/common/page/access/PermissionActions';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import AppModal from '@/domain/common/component/AppModal';
import { downloadBlob } from '@/domain/common/dataExchange/fileDownload';
import { useWorkspaceGroup, type WorkspaceOrigin } from '../appWorkspace/useWorkspaceGroup';
import { refreshAppQueries } from '@/domain/sys/base/app/appMutationKeys';
import { publicationKeys } from './publicationKeys';
import BillPreview from '../billRuntime/BillPreview';
import type { BillDefinition, ObjectKind } from '../billRuntime/types';
import { checkMasterData, matchesMasterStructure } from './masterData';
import { billDesignAccess } from './permissions';
import { billDesignApi } from './api';
import { billDesignKeys } from './queryKeys';
import type { BillDesignDetail } from './types';
import { dirty, edit, openDraft, savedEditor, step, type Editor } from './history';
import { checkInstalledReferences } from './referenceModel';
import {
  checkBindings,
  decodePackage,
  encodePackage,
  packageLimit,
  previewError,
  readableDefinition,
} from './transfer';
import DesignComparison from './DesignComparison';
import DesignBoard from './DesignBoard';
import NewDesign from './NewDesign';
import { TemplateLibrary } from './TemplatesActions';
import TemplatePublication from './TemplatePublication';
import TemplateReview from './TemplateReview';
import './billDesign.css';

const permissions = billDesignAccess.permissions;
export default function BillDesignPage(props: PageComponentProps) {
  const client = useQueryClient();
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const fileRef = useRef<HTMLInputElement>(null);
  const administrator = useUserStore(selectIsAdministrator);
  const access = usePermissionAccess(billDesignAccess.prefix);
  const canOpen = administrator && access.can(permissions.list) && access.can(permissions.catalog);
  const summaries = useQuery({
    queryKey: billDesignKeys.list(),
    queryFn: ({ signal }) => billDesignApi.list(signal),
    enabled: canOpen,
    meta: { errorPresentation: 'local-initial' },
  });
  const catalog = useQuery({
    queryKey: billDesignKeys.catalog(),
    queryFn: ({ signal }) => billDesignApi.catalog(signal),
    enabled: props.active && canOpen,
    meta: { errorPresentation: 'local-initial' },
  });
  const [editor, setEditor] = useState<Editor>();
  const [view, setView] = useState<'form' | 'list' | 'lookup'>('form');
  const [toolbox, setToolbox] = useState('tools');
  const [creating, setCreating] = useState<
    WorkspaceOrigin & { application?: string; objectKind?: ObjectKind }
  >();
  const located = useRef<string>(undefined);
  const [comparison, setComparison] = useState<BillDesignDetail>();
  const [preview, setPreview] = useState<BillDefinition>();
  const [templateMode, setTemplateMode] = useState<'library' | 'publish' | 'review'>();
  const [opening, setOpening] = useState(false);
  const [bindingId, setBindingId] = useState<string>();
  const changed = useMemo(() => Boolean(editor && dirty(editor)), [editor]);
  const list = summaries.data ?? [];
  const model = editor?.definition;
  const saved = list.find((item) => item.objectKey === model?.objectKey);
  const stale = editor?.version != null && saved && saved.version > editor.version;
  const loading = access.loading || isInitialQueryPending(catalog, summaries);
  const error =
    access.error ??
    (!access.loading && !canOpen ? createAccessDeniedError('无权打开单据设计器') : null) ??
    getBlockingQueryError(summaries) ??
    getBlockingQueryError(catalog);
  function sync(detail: BillDesignDetail) {
    client.setQueryData(billDesignKeys.detail(detail.objectKey), detail);
    setEditor((current) => {
      return current ? savedEditor(current, detail) : openDraft(detail);
    });
    void client.invalidateQueries({ queryKey: billDesignKeys.list() });
  }
  const save = useMutation({
    mutationFn: billDesignApi.save,
    onSuccess: (detail) => {
      sync(detail);
      feedback.success('草稿已保存');
    },
    onError: (failure) => {
      feedback.fromError(failure, '保存草稿失败');
      void summaries.refetch();
    },
  });
  const publish = useMutation({
    mutationFn: billDesignApi.publish,
    onSuccess: async (detail) => {
      sync(detail);
      const message = '已发布“' + detail.name + '” V' + detail.publishedVersion;
      try {
        await refreshAppQueries(
          client,
          publicationKeys([{ key: detail.objectKey, objectKind: detail.objectKind }]),
        );
        feedback.success(message);
      } catch {
        feedback.warning(message + '，部分页面刷新失败，请重新加载相关页面');
      }
    },
    onError: (failure) => feedback.fromError(failure, '发布失败'),
  });
  const plan = useMutation({
    mutationFn: billDesignApi.plan,
    onSuccess: (steps, revision) => {
      void confirm({
        type: 'warning',
        title: '确认发布“' + model?.name + '”？',
        confirmText: '发布',
        description: (
          <div className="sm-bd-plan">
            <div>
              {revision.objectKey} · 草稿版本 {revision.version}
            </div>
            <ol>
              {steps.map((description, index) => (
                <li key={index}>{description}</li>
              ))}
            </ol>
            发布后将按上述计划更新业务结构与可访问页面。
          </div>
        ),
        onConfirm: () => publish.mutateAsync(revision),
      });
    },
    onError: (failure) => feedback.fromError(failure, '预检未通过'),
  });
  const busy = loading || opening || save.isPending || publish.isPending || plan.isPending;
  const blocked = busy || Boolean(error) || !canOpen;
  const canEdit = !blocked && access.can(permissions.save);
  const group = useWorkspaceGroup(
    typeof editor?.version === 'number' ? undefined : editor,
    !canEdit,
  );
  const canRead = !blocked && access.can(permissions.detail);
  const canBrowseTemplates = canRead && access.can(permissions.templates);
  const canPublishTemplate =
    canBrowseTemplates &&
    access.can(permissions.manageTemplates) &&
    access.can(permissions.publish);
  // 撤权后同步结束模板会话，避免已隐藏的窗口继续拦截工作台定位或在重新授权时恢复。
  const templateAllowed = templateMode === 'publish' ? canPublishTemplate : canBrowseTemplates;
  if (templateMode && !busy && !templateAllowed) setTemplateMode(undefined);
  useBeforeCloseGuard(
    props.appNumber,
    props.tabKey,
    changed || save.isPending || publish.isPending,
  );

  function discard(next: () => void) {
    if (!changed) {
      next();
      return;
    }
    void confirm({
      type: 'warning',
      title: '放弃当前修改？',
      description: '“' + model?.name + '”尚未保存，切换后将丢失本次修改。',
      confirmText: '放弃修改',
      onConfirm: next,
    });
  }
  function locateView(target?: string, focus?: string) {
    setBindingId(focus);
    setView(target === 'list' ? 'list' : 'form');
    setToolbox(target === 'entity' ? 'entities' : 'tools');
  }
  async function load(objectKey: string, target?: string, focus?: string) {
    setOpening(true);
    try {
      const detail = await client.fetchQuery({
        queryKey: billDesignKeys.detail(objectKey),
        queryFn: ({ signal }) => billDesignApi.detail(objectKey, signal),
        staleTime: 0,
        meta: { errorPresentation: 'local' },
      });
      if (!readableDefinition(detail.definition)) {
        feedback.error('设计稿结构无效，请检查字段与布局绑定');
        return;
      }
      locateView(target, locateBinding(detail.definition, focus));
      setEditor(openDraft(detail));
    } catch (failure) {
      feedback.fromError(failure, '载入设计稿失败');
    } finally {
      setOpening(false);
    }
  }
  function locateBinding(definition: BillDefinition, focus?: string) {
    if (focus && definition.commands?.some((command) => focus === 'command:' + command.id))
      return focus;
    if (focus && !definition.plugins.some((item) => item.id === focus)) {
      feedback.warning('当前设计中已没有该绑定，请核对草稿与发布版本');
      return;
    }
    return focus;
  }
  function open(objectKey: string) {
    if (canRead) discard(() => void load(objectKey));
  }
  const locate = useEffectEvent((request: Record<string, string>) => {
    if (request.intent === 'new' && canEdit) {
      if (
        !catalog.data?.apps.some((item) => item.domain + '.' + item.app === request.application)
      ) {
        feedback.warning('当前应用已不在可设计范围内，请刷新目录');
        return;
      }
      setCreating({
        objectKind: request.objectKind === 'MASTER_DATA' ? 'MASTER_DATA' : 'BILL',
        application: request.application,
        workspaceGroupId: request.workspaceGroupId,
        workspaceGroupName: request.workspaceGroupName,
      });
      return;
    }
    if (!canRead || !request.objectKey) return;
    const { objectKey, view: target } = request;
    if (model?.objectKey === objectKey) {
      if (request.bindingId) setBindingId(locateBinding(model, request.bindingId));
      else if (target === 'entity') locateView(target);
      else if (target === 'form' || target === 'list') setView(target);
      return;
    }
    discard(() => void load(objectKey, target, request.bindingId));
  });
  // 保活页签可能仍有旧目录。新建必须等本次目录刷新成功，再核对工作台传入的应用。
  const awaitingCatalog =
    props.context?.intent === 'new' && (!catalog.isSuccess || catalog.fetchStatus !== 'idle');
  useEffect(() => {
    // 定位请求只消费一次。取消放弃后，再次激活设计器不能重放旧请求。
    const request = props.context;
    if (
      !props.active ||
      blocked ||
      templateMode ||
      awaitingCatalog ||
      !request?.revision ||
      located.current === request.revision
    )
      return;
    located.current = request.revision;
    locate(request);
  }, [props.active, props.context, blocked, awaitingCatalog, templateMode]);
  function createLocally() {
    // 本页新建优先，避免迟到的应用目录响应锁定用户正在填写的所属应用。
    if (props.context?.intent === 'new') located.current = props.context.revision;
    setCreating({});
  }
  function tryPreview() {
    if (!model || !catalog.data || blocked) return;
    const warning = previewError(model, catalog.data);
    if (warning) {
      feedback.warning(warning);
      return;
    }
    setPreview(model);
  }
  function trySave() {
    if (!editor || !model || !canEdit || stale) return;
    if (!model.name.trim()) {
      feedback.warning(model.masterData ? '请填写基础资料名称' : '请填写单据名称');
      return;
    }
    const issue = checkMasterData(model);
    if (issue) return feedback.warning(issue);
    if (!readableDefinition(model)) {
      feedback.warning('请检查布局和实体绑定，字段和分录编码不能使用保留名');
      return;
    }
    save.mutate({
      definition: model,
      version: editor.version,
      workspaceGroupId: group.id,
    });
  }
  function tryPublish() {
    if (
      !model ||
      !editor ||
      editor.version == null ||
      changed ||
      blocked ||
      stale ||
      !access.can(permissions.plan) ||
      !access.can(permissions.publish)
    )
      return;
    const issue = catalog.data && checkBindings(model, catalog.data);
    if (issue) {
      feedback.warning(issue);
      return;
    }
    plan.mutate({ objectKey: model.objectKey, version: editor.version });
  }
  async function importFile(file: File) {
    if (!canEdit || !canRead) return;
    if (file.size > packageLimit) {
      feedback.warning('方案包不能超过 2 MB');
      return;
    }
    setOpening(true);
    try {
      const imported = decodePackage(await file.text());
      if (!imported) {
        feedback.warning('方案包格式或布局绑定无效，请选择设计器导出的 JSON 文件');
        return;
      }
      if (
        !catalog.data?.apps.some((app) =>
          imported.objectKey.startsWith(app.domain + '.' + app.app + '.'),
        )
      ) {
        feedback.warning('请先创建或启用方案所属的应用');
        return;
      }
      const missing = catalog.data && checkBindings(imported, catalog.data);
      const existing = list.find((row) => row.objectKey === imported.objectKey);
      const target = existing ? await billDesignApi.detail(existing.objectKey) : undefined;
      if (target && existing?.version !== target.version) {
        feedback.warning('目录版本已变化，请刷新后再导入');
        return;
      }
      if (target && !!target.definition.masterData !== !!imported.masterData) {
        feedback.warning('同一对象编码不能在单据和基础资料之间切换');
        return;
      }
      const installed = target?.installed?.masterData;
      if (installed && !matchesMasterStructure(installed, imported.masterData)) {
        feedback.warning('已发布的资料结构、使用范围和分组字段不能修改');
        return;
      }
      const referenceError = checkInstalledReferences(imported, target?.installed);
      if (referenceError) {
        feedback.warning(referenceError);
        return;
      }
      void confirm({
        type: 'warning',
        title: '导入“' + imported.name + '”？',
        confirmText: '载入设计器',
        description: (
          <div className="sm-bd-plan">
            <div>{imported.objectKey}</div>
            <ol>
              {imported.entities.map((entity) => (
                <li key={entity.id}>
                  {entity.name} · {entity.tableName} · {entity.fields.length} 个字段
                </li>
              ))}
            </ol>
            <p>
              {imported.plugins.length} 项插件配置。
              {existing ? '保存将替换已有同编码草稿。' : '保存后将创建新草稿。'}
              预检并发布后才会更新业务表。
            </p>
            {missing && <p>发布前需处理以下配置。{missing}</p>}
            {changed && <strong>当前未保存的修改将丢失。</strong>}
          </div>
        ),
        // 用导入确认时展示的目标版本建立草稿，避免保存时覆盖他人的更新。
        onConfirm: () => {
          locateView();
          setEditor({
            ...openDraft({ definition: imported, installed: target?.installed }),
            version: existing?.version,
            publishedVersion: existing?.publishedVersion,
          });
        },
      });
    } catch {
      feedback.error('读取文件失败，请检查文件是否可用');
    } finally {
      setOpening(false);
    }
  }
  function restore() {
    if (!editor?.installed || !canEdit || stale) return;
    const installed = editor.installed;
    void confirm({
      type: 'warning',
      title: '恢复已发布版本？',
      description:
        '将 V' +
        editor.publishedVersion +
        ' 的定义载入草稿，当前修改可以撤销。保存前不会改动服务器上的草稿或已发布页面。',
      confirmText: '恢复',
      onConfirm: () =>
        setEditor(edit(editor, { definition: installed, selected: installed.layout.id })),
    });
  }
  const draftTitle = model?.name + ' · ' + model?.objectKey;
  const more = [
    {
      key: 'new',
      label: '新建',
      permission: permissions.save,
      disabled: !canEdit,
    },
    {
      key: 'templates',
      label: '模板库',
      permission: permissions.templates,
      disabled: !canRead,
      onClick: () => discard(() => setTemplateMode('library')),
    },
    {
      key: 'publishTemplate',
      label: '保存为业务模板',
      permission: permissions.manageTemplates,
      disabled: !canPublishTemplate || !editor?.installed || !editor.publishedVersion || stale,
      onClick: () => setTemplateMode('publish'),
    },
    {
      key: 'reviewTemplate',
      label: '模板来源与更新',
      permission: permissions.templates,
      disabled: !canRead || editor?.version == null || changed || stale,
      onClick: () => setTemplateMode('review'),
    },
    {
      key: 'import',
      label: '导入',
      permission: permissions.save,
      disabled: !canRead || !canEdit,
    },
    {
      key: 'export',
      label: '导出',
      permission: permissions.detail,
      disabled: !canRead || !model,
      onClick: () => {
        if (model)
          downloadBlob(
            new Blob([encodePackage(model)], { type: 'application/json' }),
            model.objectKey + '.json',
          );
      },
    },
    {
      key: 'compare',
      label: '对照最新草稿',
      permission: permissions.detail,
      disabled: !canRead || !model || editor?.version == null,
      onClick: async () => {
        if (!model || !canRead) return;
        setOpening(true);
        try {
          const latest = await billDesignApi.detail(model.objectKey);
          if (!readableDefinition(latest.definition)) return feedback.warning('最新设计稿结构无效');
          setComparison(latest);
          void summaries.refetch();
        } catch (failure) {
          feedback.fromError(failure, '读取最新草稿失败');
        } finally {
          setOpening(false);
        }
      },
    },
    {
      key: 'restore',
      label: '恢复已发布版本',
      permission: permissions.save,
      disabled: !editor?.installed || !canEdit || stale,
      onClick: restore,
    },
    {
      key: 'reload',
      label: '刷新',
      permission: permissions.detail,
      disabled: !canRead,
      onClick: () => {
        void summaries.refetch();
        void catalog.refetch();
        if (model && editor?.version != null) open(model.objectKey);
      },
    },
  ].filter((item) => access.can(item.permission));
  return (
    <EditPageShell
      title="单据设计器"
      fillBody
      loading={loading || opening}
      error={error}
      onRetry={() => {
        if (!canOpen) void access.refetch();
        else void Promise.all([summaries.refetch(), catalog.refetch()]);
      }}
      actions={
        <div className="sm-bd-toolbar">
          <Select
            className="sm-bd-choose"
            aria-label="打开业务对象"
            variant="underlined"
            labelRender={({ label }) => model?.name || label}
            placeholder="选择业务对象"
            value={model?.objectKey}
            showSearch={{ optionFilterProp: 'label' }}
            disabled={!canRead}
            options={[
              ...(model && !saved ? [{ value: model.objectKey, label: draftTitle }] : []),
              ...list.map((item) => ({
                value: item.objectKey,
                label: item === saved ? draftTitle : item.name + ' · ' + item.objectKey,
              })),
            ]}
            onChange={open}
          />
          {editor && (
            <>
              <Segmented<'form' | 'list' | 'lookup'>
                aria-label="设计视图"
                value={view}
                onChange={setView}
                options={[
                  { label: '表单', value: 'form' },
                  { label: '列表', value: 'list' },
                  ...(model?.masterData ? [{ label: '选择', value: 'lookup' as const }] : []),
                ]}
              />
              <span className="sm-bd-status">
                {stale
                  ? '草稿已更新，请刷新'
                  : changed
                    ? '未保存'
                    : editor.version != null
                      ? '草稿 ' + editor.version
                      : '新建'}
                {editor.publishedVersion ? ' · 已发布 V' + editor.publishedVersion : ''}
              </span>
              {group.choice}
            </>
          )}
          <div className="sm-bd-global-actions">
            {editor && (
              <>
                <Button
                  type="text"
                  disabled={!canEdit || !editor.past.length}
                  onClick={() => setEditor(step(editor, true))}
                >
                  撤销
                </Button>
                <Button
                  type="text"
                  disabled={!canEdit || !editor.future.length}
                  onClick={() => setEditor(step(editor, false))}
                >
                  重做
                </Button>
              </>
            )}
            <Dropdown
              trigger={['click']}
              menu={{
                items: more,
                onClick: ({ key }) => {
                  if (key === 'new') createLocally();
                  if (key === 'import') fileRef.current?.click();
                },
              }}
              disabled={blocked || !more.length}
            >
              <Button type="text">更多</Button>
            </Dropdown>
            <PermissionActions
              prefix={billDesignAccess.prefix}
              actions={[
                ...(!editor
                  ? [
                      {
                        key: 'new',
                        label: '新建',
                        permission: permissions.save,
                        disabled: !canEdit,
                        onClick: createLocally,
                      },
                    ]
                  : []),
                {
                  key: 'preview',
                  label: '预览',
                  type: 'default',
                  disabled: blocked || !model,
                  onClick: tryPreview,
                },
                {
                  key: 'publish',
                  label: '预检发布',
                  type: 'default',
                  permission: permissions.publish,
                  disabled:
                    blocked ||
                    changed ||
                    editor?.version == null ||
                    stale ||
                    !access.can(permissions.plan),
                  loading: plan.isPending || publish.isPending,
                  onClick: tryPublish,
                },
                {
                  key: 'save',
                  label: '保存草稿',
                  permission: permissions.save,
                  disabled: !canEdit || !model || !changed || stale,
                  loading: save.isPending,
                  onClick: trySave,
                },
              ]}
            />
          </div>
          <input
            hidden
            ref={fileRef}
            type="file"
            accept=".json,application/json"
            onChange={(event) => {
              const file = event.target.files?.[0];
              event.target.value = '';
              if (file) void importFile(file);
            }}
          />
        </div>
      }
    >
      <div
        className="sm-bd-main"
        inert={!canEdit}
        onKeyDown={(event) => {
          // 输入框保留浏览器的文字撤销，画布和面板命令以完整设计操作为单位。
          if (
            !canEdit ||
            !editor ||
            !(event.ctrlKey || event.metaKey) ||
            event.altKey ||
            !(event.target instanceof HTMLElement) ||
            event.target.closest('input, textarea, [contenteditable="true"]')
          )
            return;
          const key = event.key.toLowerCase();
          if (key !== 'z' && key !== 'y') return;
          event.preventDefault();
          setEditor(step(editor, key === 'z' && !event.shiftKey));
        }}
      >
        {catalog.data && editor ? (
          <DesignBoard
            key={editor.definition.objectKey}
            editor={editor}
            bindingId={bindingId}
            clearBinding={() => setBindingId(undefined)}
            toolbox={toolbox}
            onToolboxChange={setToolbox}
            view={view}
            catalog={catalog.data}
            onEdit={(updated) => {
              if (canEdit) setEditor(updated);
            }}
          />
        ) : (
          !loading &&
          !error && (
            <div className="sm-bd-welcome">
              <Empty description={list.length ? '选择业务对象继续设计' : '暂无业务对象设计'}>
                <Space>
                  <Button type="primary" onClick={createLocally}>
                    新建业务对象
                  </Button>
                  <Button onClick={() => fileRef.current?.click()}>导入方案</Button>
                </Space>
              </Empty>
              {list.length > 0 && (
                <div className="sm-bd-summaries">
                  {list.map((item) => (
                    <button type="button" key={item.objectKey} onClick={() => open(item.objectKey)}>
                      <span>{item.name}</span>
                      {item.objectKey}
                      <span>{item.publishedVersion ? 'V' + item.publishedVersion : '未发布'}</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )
        )}
      </div>
      {templateMode === 'library' && canBrowseTemplates && (
        <TemplateLibrary
          {...creating}
          onClose={() => setTemplateMode(undefined)}
          onCreated={(key) => {
            setTemplateMode(undefined);
            setCreating(undefined);
            group.reset();
            void load(key);
          }}
        />
      )}
      {templateMode === 'publish' &&
        canPublishTemplate &&
        editor?.installed &&
        !!editor.publishedVersion && (
          <TemplatePublication
            design={{
              objectKey: editor.installed.objectKey,
              name: editor.installed.name,
              publishedVersion: editor.publishedVersion,
            }}
            onClose={() => setTemplateMode(undefined)}
          />
        )}
      {templateMode === 'review' && canBrowseTemplates && editor?.version != null && (
        <TemplateReview
          definition={editor.definition}
          version={editor.version}
          editable={canEdit && !stale && !changed}
          onClose={() => setTemplateMode(undefined)}
          onApplied={() => {
            setTemplateMode(undefined);
            void load(editor.definition.objectKey);
          }}
        />
      )}
      {creating && catalog.data && canEdit && (
        <NewDesign
          open={templateMode !== 'library'}
          objectKind={creating.objectKind}
          application={creating.application}
          catalog={catalog.data}
          list={list}
          onLibrary={
            canBrowseTemplates ? () => discard(() => setTemplateMode('library')) : undefined
          }
          onClose={() => setCreating(undefined)}
          onSubmit={(definition) => {
            discard(() => {
              locateView();
              // 单据设计器复用页签，新建时恢复当前工作台分组，不能沿用上一份草稿的勾选状态。
              group.reset();
              setEditor(
                openDraft({
                  definition,
                  workspaceGroupId: creating.workspaceGroupId,
                  workspaceGroupName: creating.workspaceGroupName,
                }),
              );
              setCreating(undefined);
            });
          }}
        />
      )}
      {comparison && model && canRead && (
        <DesignComparison saved={comparison} model={model} close={() => setComparison(undefined)} />
      )}
      {preview && !error && (
        <AppModal
          open
          width={1180}
          resizable
          bodyMode="fixed"
          title={preview.name + ' · 预览'}
          onCancel={() => setPreview(undefined)}
          footer={<Button onClick={() => setPreview(undefined)}>关闭</Button>}
        >
          <div className="sm-bd-preview">
            <BillPreview definition={preview} initialMode={view === 'form' ? 'add' : view} />
          </div>
        </AppModal>
      )}
    </EditPageShell>
  );
}
