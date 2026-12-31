import { useEffect, useEffectEvent, useMemo, useRef, useState } from 'react';
import { Alert, Button, ConfigProvider, Select } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { PermissionActions } from '@/domain/common/page/access/PermissionActions';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { useBeforeCloseGuard } from '@/domain/common/page/tab/useBeforeCloseGuard';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useWorkspaceGroup } from '@/domain/sys/development/appWorkspace/useWorkspaceGroup';
import { useWorkspaceBinding } from '@/domain/sys/development/appWorkspace/useWorkspaceBinding';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { designApi } from './api';
import { designAccess } from './permissions';
import { designKeys } from './queryKeys';
import { FlowCanvas } from './FlowCanvas';
import { TrialInputs } from './TrialInputs';
import { VersionAuthorization } from './VersionAuthorization';
import { Properties } from './Properties';
import ReadOnlyFlow from './ReadOnlyFlow';
import {
  checkDraft,
  createEdge,
  createNode,
  draftModel,
  edgeText,
  hasAutomation,
  newDraft,
  nodeNames,
  palette,
  parseModel,
  removeCell,
  selectedService,
  trialVariables,
  versionChanges,
  type PaletteType,
} from './model';
import type { Draft, FlowModel } from './types';

interface History {
  past: Draft[];
  present?: Draft;
  future: Draft[];
}
const initialHistory: History = { past: [], future: [] };

function revisionLabel(released: string, current?: string | null) {
  if (released === current) return 'V' + released;
  return 'V' + released + (current ? '（当前 V' + current + '）' : '（当前不可用）');
}

export default function DesignEditPage(props: PageComponentProps) {
  const designer = useRef<HTMLDivElement>(null);
  const focusDesigner = () => designer.current?.focus({ preventScroll: true });
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const queryClient = useQueryClient();
  const controls = usePermissionAccess(designAccess.prefix);
  const { can } = controls;
  const canView = can(designAccess.permissions.detail);
  const { afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    designKeys.all,
    canView,
  );
  const canOpen = can(
    props.billId ? designAccess.permissions.detail : designAccess.permissions.save,
  );
  const administrator = useUserStore(selectIsAdministrator);
  const detail = useQuery({
    queryKey: designKeys.detail(props.billId),
    queryFn: () => designApi.detail(props.billId!),
    enabled: props.active && !!props.billId && canOpen,
    meta: { errorPresentation: 'local-initial' },
  });
  const businesses = useQuery({
    queryKey: designKeys.businesses,
    queryFn: designApi.businesses,
    enabled: props.active && !props.billId && canOpen,
    meta: { errorPresentation: 'local-initial' },
  });
  const [releaseId, setReleaseId] = useState<string>();
  const releases = useQuery({
    queryKey: designKeys.versions(props.billId ?? ''),
    queryFn: () => designApi.versions(props.billId!),
    enabled: Boolean(props.billId && canOpen && releaseId !== undefined),
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(detail.data);
  const row = snapshot.data;
  const [empty] = useState(newDraft);
  const baseline = useMemo(() => {
    if (!row) return empty;
    const model = parseModel(row.model);
    return model
      ? { model: draftModel(model), code: row.code, name: row.name, businessType: row.businessType }
      : undefined;
  }, [empty, row]);
  const [history, setHistory] = useState<History>(initialHistory);
  const [selected, setSelected] = useState<string>();
  const [linkSource, setLinkSource] = useState<string>();
  const [samples, setSamples] = useState<Record<string, string>>();
  const [leftOpen, setLeftOpen] = useState(true);
  const [rightOpen, setRightOpen] = useState(true);
  const draft = history.present ?? baseline ?? empty;
  const { model } = draft;
  const serializedModel = useMemo(() => JSON.stringify(model), [model]);
  const dirty = Boolean(
    history.present && JSON.stringify(history.present) !== JSON.stringify(baseline),
  );
  // 业务键保存后不可变。切回设计页时只更新服务目录和字段契约，保留编辑快照中的节点和乐观锁版本。
  const workspaceApp = props.context?.application;
  const availableBusinesses = useMemo(() => {
    if (!props.billId) {
      const rows = businesses.data ?? [];
      if (!workspaceApp) return rows;
      const prefix = workspaceApp.replace('.', '/') + '/';
      return rows.filter((item) => item.featureKey.startsWith(prefix));
    }
    const bound = detail.data?.boundBusiness;
    if (!bound) return [];
    return [bound.directoryHidden ? { ...bound, boundDefinitionId: props.billId } : bound];
  }, [businesses.data, props.billId, detail.data?.boundBusiness, workspaceApp]);
  const business = availableBusinesses.find((item) => item.key === draft.businessType);
  const unavailable = Boolean(row && !business);
  const activeNode = model.nodes.find((node) => node.id === selected);
  const activeEdge = model.edges.find((edge) => edge.id === selected);
  const releaseError = getBlockingQueryError(releases);
  const versions = releaseError ? undefined : releases.data;
  const version = releaseId ? versions?.find((item) => item.id === releaseId) : versions?.[0];
  const releasedModel = useMemo(
    () => (releaseId !== undefined && version ? parseModel(version.model) : null),
    [releaseId, version],
  );
  const changes = releasedModel ? versionChanges(releasedModel, model) : [];
  if (releasedModel && version?.name !== draft.name) changes.unshift('修改流程名称');
  const loading =
    controls.loading ||
    isInitialQueryPending(detail) ||
    (businesses.isEnabled && isInitialQueryPending(businesses));
  const error =
    controls.error ??
    (!controls.loading && !canOpen ? createAccessDeniedError('无权打开流程设计') : null) ??
    getBlockingQueryError(detail) ??
    (businesses.isEnabled ? getBlockingQueryError(businesses) : null) ??
    (!baseline
      ? new ApiError({ source: 'PROTOCOL', message: '无法读取流程模型，请检查版本' })
      : null);
  const save = useCommandMutation({
    mutationFn: designApi.save,
    onSuccess: async (saved) => {
      if (canView) queryClient.setQueryData(designKeys.detail(saved.id), saved);
      setHistory(initialHistory);
      snapshot.release();
      await afterSave(saved.id);
    },
  });
  const publish = useCommandMutation({
    mutationFn: designApi.publish,
    onSuccess: async () => {
      setHistory(initialHistory);
      snapshot.release();
      await queryClient.invalidateQueries({ queryKey: designKeys.all }, { throwOnError: true });
    },
    successMessage: '流程版本已发布，请在流程管理中配置生效方案',
  });
  const simulate = useCommandMutation({
    mutationFn: designApi.simulate,
    gcTime: 0,
    onSuccess: (result, input) => {
      if (input.businessType !== draft.businessType || input.model !== serializedModel) {
        feedback.warning('流程设计已变化，请重新模拟');
        return;
      }
      setSamples(undefined);
      selectCell();
      feedback.success('已模拟经过 ' + result.nodeIds.length + ' 个节点');
    },
  });
  // 同一条连线可能只改了条件。后台刷新或旧请求晚到时，按原请求的完整模型核对路线。
  const trace =
    simulate.variables?.businessType === draft.businessType &&
    simulate.variables.model === serializedModel
      ? simulate.data
      : undefined;
  const busy = loading || save.isPending || publish.isPending || simulate.isPending;
  const restricted = !administrator && hasAutomation(model);
  // 受限流程只供非管理员查阅，除隐藏脚本外，业务服务与变量通知也不得校验或模拟。
  const scriptHidden = !administrator && model.nodes.some((node) => node.type === 'script');
  if (samples && (error || restricted || !canView)) setSamples(undefined);
  if (releaseId !== undefined && (error || !canView)) setReleaseId(undefined);
  const canEdit =
    can(designAccess.permissions.save) &&
    props.operationType !== OperationType.VIEW &&
    !restricted &&
    !unavailable;
  const disabled = busy || Boolean(error) || !canEdit;
  const group = useWorkspaceGroup(props.billId ? undefined : props.context, disabled);
  // 发布已保存的版本有独立权限，审核发布人员无需具备修改草稿的权限。
  const publishDisabled =
    busy ||
    detail.isFetching ||
    Boolean(error) ||
    restricted ||
    dirty ||
    !row ||
    unavailable ||
    snapshot.changed;
  useBeforeCloseGuard(
    props.appNumber,
    savedWithoutDetail ? undefined : props.tabKey,
    dirty || save.isPending || publish.isPending,
  );
  function edit(next: Draft) {
    if (disabled || (!administrator && hasAutomation(next.model))) return;
    snapshot.capture();
    simulate.reset();
    setHistory({ present: next, past: [...history.past.slice(-49), draft], future: [] });
  }
  // 选中对象切换或清空时同步退出连线，避免下一次查看节点被当成连接操作。
  function selectCell(id?: string) {
    setSelected(id);
    setLinkSource(undefined);
  }
  useWorkspaceBinding(props, !busy && !error && !!row, (binding) => {
    const node = model.nodes.find((item) => item.type === 'script' && item.id === binding);
    selectCell(node?.id);
    if (node) setRightOpen(true);
    return !!node;
  });
  function setModel(next: FlowModel, focusId?: string) {
    edit({ ...draft, model: next });
    // 拖动的焦点随本次变更提交，不能再把它当成点击目标，否则会拿移动前的模型新建连线。
    if (focusId) {
      focusDesigner();
      selectCell(focusId);
      setRightOpen(true);
    }
  }
  function select(id?: string) {
    focusDesigner();
    if (linkSource && id && !disabled) {
      const target = model.nodes.find((item) => item.id === id);
      if (!target || target.type === 'start' || id === linkSource) {
        feedback.warning('请选择其他节点作为连线目标');
        return;
      }
      const edge = createEdge(model, linkSource, id);
      setModel({ ...model, edges: [...model.edges, edge] });
      selectCell(edge.id);
    } else selectCell(id);
    setRightOpen(true);
  }
  function add(kind: PaletteType) {
    // 点击添加使用竖向空位，避免覆盖已有节点。拖放仍按鼠标位置落点。
    let index = 0;
    let point: { x: number; y: number };
    do {
      point = { x: 287 + Math.floor(index / 3) * 184, y: 40 + (index % 3) * 128 };
      index++;
    } while (
      model.nodes.some(
        (item) => Math.abs(point.x - item.x) < 156 && Math.abs(point.y - item.y) < 90,
      )
    );
    const node = createNode(kind, point);
    setModel({ ...model, nodes: [...model.nodes, node] }, node.id);
  }
  function validate() {
    if (draft.businessType && !business) {
      feedback.warning('绑定的业务定义不可用，请核对业务模块和功能目录');
      return false;
    }
    const violation = checkDraft(draft, business);
    if (violation) {
      selectCell(violation.id);
      setRightOpen(true);
      feedback.warning(violation.message);
      return false;
    }
    return true;
  }
  function erase() {
    if (disabled || !selected || (!activeNode && !activeEdge)) return;
    const count = model.edges.filter((edge) =>
      [edge.source, edge.target].includes(selected),
    ).length;
    void confirm({
      type: 'delete',
      title: activeNode ? '删除节点？' : '删除连线？',
      description: activeNode
        ? activeNode.name + '，将同时移除 ' + count + ' 条关联连线。'
        : activeEdge?.label || '确定删除所选连线？',
      onConfirm: () => {
        focusDesigner();
        setModel(removeCell(model, selected));
        selectCell();
      },
    });
  }
  function travel(back: boolean) {
    const target = back ? history.past.at(-1) : history.future[0];
    if (!target || disabled) return;
    focusDesigner();
    setHistory({
      present: target,
      past: back ? history.past.slice(0, -1) : [...history.past, draft],
      future: back ? [draft, ...history.future] : history.future.slice(1),
    });
    selectCell();
    simulate.reset();
  }
  const handleShortcut = useEffectEvent((event: KeyboardEvent) => {
    const target = event.target;
    // 弹层由 portal 挂在外部；表单、脚本编辑器中的撤销和删除由控件自己处理。
    if (
      !props.active ||
      disabled ||
      event.defaultPrevented ||
      event.isComposing ||
      event.altKey ||
      event.metaKey ||
      event.shiftKey ||
      !(target instanceof Element) ||
      !designer.current ||
      (target !== document.body && !designer.current.contains(target)) ||
      target.closest(
        'input, textarea, select, [contenteditable], [role="combobox"], [role="textbox"]',
      )
    )
      return;
    // 确认删除或条件编辑后，弹窗可能将焦点归还给 body，此时仍应能连续撤销。
    if (
      target === document.body &&
      Array.from(document.querySelectorAll('[role="dialog"], [role="alertdialog"]')).some(
        (dialog) => dialog.getClientRects().length,
      )
    )
      return;
    const key = event.key.toLowerCase();
    if (event.ctrlKey && (key === 'z' || key === 'y')) {
      event.preventDefault();
      travel(key === 'z');
    } else if (!event.ctrlKey && key === 'delete' && selected && !event.repeat) {
      event.preventDefault();
      erase();
    }
  });
  useEffect(() => {
    if (!props.active || disabled) return;
    const onKey = (event: KeyboardEvent) => handleShortcut(event);
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [props.active, disabled]);
  function saveDraft() {
    if (disabled) return;
    if (!draft.name.trim() || !draft.code.trim() || !draft.businessType) {
      selectCell();
      setRightOpen(true);
      feedback.warning('请填写流程编码、名称并选择业务单据');
      return;
    }
    if (!props.billId && !business) {
      feedback.warning('请选择当前可用的业务单据');
      return;
    }
    save.mutate({
      workspaceGroupId: group.id,
      id: row?.id,
      version: row?.version,
      code: draft.code.trim(),
      name: draft.name.trim(),
      businessType: draft.businessType,
      model: serializedModel,
    });
  }
  function publishDraft() {
    if (!row || publishDisabled || !validate()) return;
    void confirm({
      type: 'warning',
      title: '发布流程版本？',
      description:
        '「' +
        row.name +
        '」发布后版本不可修改。现有审批和生效方案仍使用原版本。' +
        (business?.revision ||
        model.nodes.some((node) => selectedService(business, node.service)?.revision)
          ? '本次发布将固定发布时生效的单据和业务服务版本。'
          : ''),
      confirmText: '发布',
      onConfirm: () => publish.mutateAsync({ id: row.id, version: row.version }),
    });
  }
  function restoreVersion() {
    if (!releasedModel || !version || disabled || (!administrator && hasAutomation(releasedModel)))
      return;
    void confirm({
      type: 'warning',
      title: '载入 V' + version.publishedVersion + ' 到当前草稿？',
      description: '替换当前编辑中的名称、节点、连线和变量，可撤销。保存或发布前不会影响其他人。',
      confirmText: '载入',
      onConfirm: () => {
        edit({ ...draft, name: version.name, model: draftModel(releasedModel) });
        selectCell();
        setReleaseId(undefined);
      },
    });
  }
  if (savedWithoutDetail) return null;
  const selectOptions = [
    ...model.nodes.map((node) => ({
      value: node.id,
      label: node.name + ' · ' + nodeNames[node.type],
    })),
    ...model.edges.map((edge) => ({
      value: edge.id,
      label:
        (edgeText(edge) || '连线') +
        ' · ' +
        model.nodes.find((node) => node.id === edge.source)?.name +
        ' → ' +
        model.nodes.find((node) => node.id === edge.target)?.name,
    })),
  ];
  return (
    <EditPageShell
      fillBody
      title={draft.name || '流程设计器'}
      loading={loading}
      error={error}
      onRetry={() => {
        if (!canOpen) void controls.refetch();
        else
          void Promise.all([
            detail.isEnabled && detail.refetch(),
            businesses.isEnabled && businesses.refetch(),
          ]);
      }}
      actions={
        <>
          <PermissionActions
            prefix={designAccess.prefix}
            actions={[
              {
                key: 'save',
                label: '保存',
                permission: designAccess.permissions.save,
                onClick: saveDraft,
                disabled,
                loading: save.isPending,
              },
              {
                key: 'check',
                label: '校验',
                onClick: () => {
                  if (validate()) feedback.success('流程结构校验通过');
                },
                disabled: busy || restricted || Boolean(error),
              },
              {
                key: 'publish',
                label: '发布',
                permission: designAccess.permissions.publish,
                onClick: publishDraft,
                disabled: publishDisabled,
                loading: publish.isPending,
              },
              {
                key: 'simulate',
                label: '模拟测试',
                permission: designAccess.permissions.detail,
                onClick: () => {
                  if (validate()) setSamples({});
                },
                disabled: busy || restricted || Boolean(error),
              },
              {
                key: 'versions',
                label: '发布版本',
                permission: designAccess.permissions.detail,
                disabled: busy || !row,
                onClick: () => setReleaseId(''),
              },
              { key: 'exit', label: '退出', disabled: busy, onClick: exit },
            ]}
          />
          {group.choice}
        </>
      }
    >
      {!loading && (
        <div
          className="sm-wf-designer"
          ref={designer}
          role="group"
          aria-label="流程设计器"
          tabIndex={-1}
          inert={busy || Boolean(error)}
        >
          {unavailable && <Alert type="warning" title="绑定的业务定义不可用，当前流程仅供查看" />}
          {business?.directoryHidden && (
            <Alert type="info" title="此业务已从功能目录隐藏，已有流程仍可维护" />
          )}
          {snapshot.changed && (
            <Alert type="warning" title="流程已被他人修改，当前草稿保留，请核对后再保存" />
          )}
          {restricted && (
            <Alert
              type="warning"
              title={
                scriptHidden
                  ? '脚本正文仅管理员可见，当前流程仅供查看，无法校验、模拟或发布'
                  : '涉及业务服务或变量消息模板，当前流程仅供查看，无法校验、模拟或发布'
              }
            />
          )}
          <div className="sm-wf-toolbar">
            <Button type="link" onClick={() => setLeftOpen(!leftOpen)}>
              {leftOpen ? '收起节点' : '展开节点'}
            </Button>
            <Button
              type="link"
              aria-keyshortcuts="Control+Z"
              title="撤销 (Ctrl+Z)"
              disabled={disabled || !history.past.length}
              onClick={() => travel(true)}
            >
              撤销
            </Button>
            <Button
              type="link"
              aria-keyshortcuts="Control+Y"
              title="重做 (Ctrl+Y)"
              disabled={disabled || !history.future.length}
              onClick={() => travel(false)}
            >
              重做
            </Button>
            <Button
              type="link"
              disabled={disabled || !activeNode || activeNode.type === 'end'}
              onClick={() => setLinkSource(linkSource ? undefined : activeNode?.id)}
            >
              {linkSource ? '取消连线' : '连线'}
            </Button>
            <Button
              danger
              type="link"
              disabled={disabled || (!activeNode && !activeEdge)}
              aria-keyshortcuts="Delete"
              title="删除 (Delete)"
              onClick={erase}
            >
              删除
            </Button>
            <Select
              variant="underlined"
              aria-label="定位节点或连线"
              className="sm-wf-locator"
              value={selected}
              options={selectOptions}
              onChange={select}
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              placeholder="流程信息"
            />
            {trace && (
              <Button type="link" onClick={() => simulate.reset()}>
                清除模拟
              </Button>
            )}
            <Button type="link" onClick={() => setRightOpen(!rightOpen)}>
              {rightOpen ? '收起属性' : '展开属性'}
            </Button>
          </div>
          <div className="sm-wf-designer-body">
            {leftOpen && (
              <aside className="sm-wf-palette">
                <h4>常用节点</h4>
                {palette.map((kind) => {
                  const blocked =
                    disabled || (!administrator && (kind === 'service' || kind === 'script'));
                  return (
                    <Button
                      key={kind}
                      type="text"
                      disabled={blocked}
                      draggable={!blocked}
                      onDragStart={(event) =>
                        event.dataTransfer.setData('application/x-workflow-node', kind)
                      }
                      onClick={() => add(kind)}
                    >
                      <span className={'sm-wf-symbol sm-wf-symbol-' + kind} />
                      {kind === 'joint' ? '会审' : nodeNames[kind]}
                    </Button>
                  );
                })}
              </aside>
            )}
            <FlowCanvas
              model={model}
              trace={trace}
              selected={selected}
              onSelect={select}
              onChange={canEdit ? setModel : undefined}
            />
            {/* 脚本参考和展开的变量表属于独立弹框，阻断时一并关闭。连线面板自行隐藏弹框并保留未确认的条件。 */}
            {rightOpen && (!error || activeEdge) && (
              <aside className="sm-wf-properties" key={selected ?? 'flow'}>
                <ConfigProvider componentDisabled={disabled}>
                  <Properties
                    draft={draft}
                    snapshot={snapshot}
                    businesses={availableBusinesses}
                    lockedBusiness={Boolean(row)}
                    onChange={edit}
                    selected={selected}
                    onSelect={select}
                    disabled={disabled}
                  />
                </ConfigProvider>
              </aside>
            )}
          </div>
          <div className="sm-wf-status">
            {linkSource
              ? '请选择目标节点'
              : dirty
                ? '有未保存的修改'
                : !canEdit
                  ? '只读'
                  : row
                    ? '已保存'
                    : '新建流程'}{' '}
            · {model.nodes.length} 个节点 · {model.edges.length} 条连线
          </div>
        </div>
      )}
      {samples && !error && !restricted && canView && (
        <AppModal
          title="模拟测试"
          open
          width={820}
          bodyMode="fixed"
          closeDisabled={simulate.isPending}
          onCancel={() => setSamples(undefined)}
          footer={
            <>
              <Button onClick={() => setSamples(undefined)} disabled={simulate.isPending}>
                取消
              </Button>
              <Button
                type="primary"
                loading={simulate.isPending}
                onClick={() =>
                  simulate.mutate({
                    businessType: draft.businessType,
                    definitionId: business?.boundDefinitionId,
                    model: serializedModel,
                    variables: trialVariables(business, samples),
                  })
                }
              >
                模拟路线
              </Button>
            </>
          }
        >
          <div className="sm-wf-fields sm-wf-dialog">
            <p className="sm-wf-hint">使用样例数据试算，不生成任务、消息或业务单据。</p>
            <TrialInputs
              business={business}
              model={model}
              samples={samples}
              disabled={simulate.isPending}
              onChange={setSamples}
            />
          </div>
        </AppModal>
      )}
      {releaseId !== undefined && !error && canView && (
        <AppModal
          title="已发布版本"
          open
          width={920}
          bodyMode="fixed"
          onCancel={() => setReleaseId(undefined)}
          footer={
            <>
              <Button onClick={() => setReleaseId(undefined)}>关闭</Button>
              {!disabled && releasedModel && (administrator || !hasAutomation(releasedModel)) && (
                <Button type="primary" onClick={restoreVersion} disabled={!changes.length}>
                  载入草稿
                </Button>
              )}
            </>
          }
        >
          <div className="sm-wf-dialog">
            {releaseError ? (
              <RequestErrorState error={releaseError} onRetry={() => void releases.refetch()} />
            ) : (
              <div className="sm-wf-fields">
                <Select
                  variant="underlined"
                  aria-label="发布版本"
                  loading={releases.isLoading}
                  value={version?.id}
                  placeholder="暂无已发布版本"
                  options={versions?.map((item) => ({
                    label: 'V' + item.publishedVersion + ' · ' + item.name,
                    value: item.id,
                  }))}
                  onChange={setReleaseId}
                />
                {version && releasedModel && props.billId && (
                  <VersionAuthorization
                    key={version.id + '-' + version.version}
                    definitionId={props.billId}
                    release={version}
                  />
                )}
                {version && <ReadOnlyFlow model={version.model} />}
                {releasedModel?.businessRevision && (
                  <p className="sm-wf-hint">
                    发布时单据版本{' '}
                    {revisionLabel(releasedModel.businessRevision, business?.revision)}
                  </p>
                )}
                {releasedModel?.nodes.map(
                  (node) =>
                    node.serviceRevision && (
                      <p className="sm-wf-hint" key={node.id}>
                        节点「{node.name}」发布时服务版本{' '}
                        {revisionLabel(
                          node.serviceRevision,
                          selectedService(business, node.service)?.revision,
                        )}
                      </p>
                    ),
                )}
                {releasedModel &&
                  !administrator &&
                  (scriptHidden || releasedModel.nodes.some((node) => node.type === 'script')) && (
                    <p className="sm-wf-hint">版本比对仅包含可见信息，不比较脚本正文。</p>
                  )}
                {releasedModel &&
                  (changes.length ? (
                    <details className="sm-wf-hint">
                      <summary>当前草稿相对该版本的变更（{changes.length}）</summary>
                      {changes.map((change, index) => (
                        <p key={index}>{change}</p>
                      ))}
                    </details>
                  ) : (
                    <p className="sm-wf-hint">当前草稿与该发布版本的可见流程配置一致。</p>
                  ))}
              </div>
            )}
          </div>
        </AppModal>
      )}
    </EditPageShell>
  );
}
