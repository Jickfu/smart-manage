import { useMemo, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Empty, Flex, Spin, Tag, type FormInstance } from 'antd';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useWorkspaceGroup } from '../appWorkspace/useWorkspaceGroup';
import { useWorkspaceBinding } from '../appWorkspace/useWorkspaceBinding';
import { useUserStore } from '@/stores/user';
import { billConversionApi } from './api';
import { billConversionAccess } from './permissions';
import { featureQueryKeys } from '@/domain/sys/base/feature/queryKeys';
import { billConversionKeys } from './queryKeys';
import RebindModal from './RebindModal';
import { eligible } from './routes';
import { ruleFields } from './ruleFields';
import { RuleIssues } from './RuleIssues';
import RuleSettings from './RuleSettings';
import type { Design } from './ruleVersion';
import SimulationDialog from './SimulationDialog';
import type { Issue, Probe, RuleDetail } from './types';
import { useConversionDirectory } from './useConversionDirectory';
import { useRuleDesign } from './useRuleDesign';
import { useRuleFile } from './useRuleFile';
import DraftRecovery from '../delivery/DraftRecovery';

const permissions = billConversionAccess.permissions;

export default function BillConversionEditPage(props: PageComponentProps) {
  const { billId, operationType, appNumber, tabKey } = props;
  const directory = useConversionDirectory(
    operationType === OperationType.ADDNEW ? 'create' : 'detail',
  );
  const { can, allowed } = directory;
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const queryClient = useQueryClient();
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const { afterSave, exit, isAddNew, savedWithoutDetail } = useEditSavePostCommit(
    props,
    (id) => [billConversionKeys.lists(), billConversionKeys.detail(id)],
    can(permissions.detail),
  );
  const detailQuery = useQuery({
    queryKey: billConversionKeys.detail(billId ?? ''),
    queryFn: ({ signal }) => billConversionApi.detail(billId!, signal),
    enabled: allowed && !!billId,
    meta: { errorPresentation: 'local-initial' },
  });
  const catalog = useQuery({
    queryKey: billConversionKeys.catalog(),
    queryFn: ({ signal }) => billConversionApi.catalog(signal),
    enabled: allowed,
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const error =
    directory.error ?? getBlockingQueryError(detailQuery) ?? getBlockingQueryError(catalog);
  const loading = directory.loading || isInitialQueryPending(detailQuery, catalog);
  const detail = allowed && !error ? snapshot.data : undefined;
  const workspaceApp = isAddNew ? props.context?.application : undefined;
  const initialSource = workspaceApp
    ? directory.objects.find(
        (item) =>
          item.objectKey === props.context?.sourceKey &&
          item.objectKey.startsWith(workspaceApp + '.') &&
          eligible(item, 'source'),
      )
    : undefined;
  const initial = useMemo(
    () =>
      detail
        ? {
            number: detail.number,
            name: detail.name,
            source: detail.sourceSnapshot,
            target: detail.targetSnapshot,
          }
        : { source: initialSource },
    [detail, initialSource],
  );
  const editor = useRuleDesign(detail, directory.objects, initialSource);
  const { design, source, target, stale, unavailable } = editor;
  const [issues, setIssues] = useState<Issue[]>([]);
  const [focus, setFocus] = useState<Issue>();
  useWorkspaceBinding(props, !loading && !error && !!design, (binding) => {
    if (binding.startsWith('issue:')) {
      const [, scope, fieldId] = binding.split(':');
      if (!scope) return false;
      const grouping = design?.rule.grouping;
      const groupFields = grouping
        ? [...grouping.headFields, ...grouping.lineFields, ...grouping.parameters]
        : [];
      // 已保存的草稿可能先于发布版调整了字段，不能按原行号选中别的配置。
      const matched =
        !fieldId ||
        (scope === 'grouping'
          ? groupFields.includes(fieldId)
          : design?.rule.mappings.some(
              ({ target }) => target.scope === scope && target.fieldId === fieldId,
            ) ||
            design?.rule.entries.some(
              (entry) => entry.targetEntryId === scope && entry.targetQuantityFieldId === fieldId,
            ));
      setFocus(matched ? { scope, fieldId: fieldId || undefined, message: '投用检查' } : undefined);
      return !!matched;
    }
    const found = design?.rule.plugins.some((item) => item.key === binding) ?? false;
    setFocus(found ? { scope: 'plugin', fieldId: binding, message: '插件绑定' } : undefined);
    return found;
  });
  const [probes, setProbes] = useState<Probe[]>([]);
  const [rebind, setRebind] = useState(false);
  const [simulationOrg, setSimulationOrg] = useState<string>();
  const form = useRef<FormInstance | null>(null);
  const editable = allowed && can(permissions.save) && operationType !== OperationType.VIEW;
  const ready =
    allowed &&
    !loading &&
    !error &&
    !!design &&
    !snapshot.changed &&
    !editor.loading &&
    !stale &&
    !unavailable;

  function refresh() {
    directory.refresh();
    if (detailQuery.isEnabled) void detailQuery.refetch();
    if (catalog.isEnabled) void catalog.refetch();
    editor.refresh();
  }
  function resetIssues() {
    setIssues([]);
    setFocus(undefined);
  }
  function updateDesign(next: Design) {
    // 手动重绑与映射不经过 Form.onValuesChange，需要在查询刷新之前同步固定本次修改的来源版本。
    snapshot.capture();
    editor.update(next);
    resetIssues();
  }
  function resetPair() {
    void confirm({
      type: 'warning',
      title: '重新选择源单据和目标单据？',
      description:
        '将清空当前对象对的映射、条件、下推与反写设置、插件及临时试算项。规则编码和名称会保留。',
      confirmText: '重新选择',
      onConfirm: () => {
        form.current?.setFieldsValue({ source: null, target: null });
        editor.clear();
        resetIssues();
        setProbes([]);
      },
    });
  }
  async function committed(result: RuleDetail, published: boolean) {
    // 使用命令返回的完整快照更新版本，即使后续刷新失败，也不会再次提交旧版本。
    if (can(permissions.detail))
      queryClient.setQueryData(billConversionKeys.detail(result.id), result);
    // 规则发布会改变流程可选的业务服务，平台不能反向依赖可选流程领域的查询键。
    if (published) void queryClient.invalidateQueries({ queryKey: featureQueryKeys.all });
    await afterSave(result.id, published ? '已发布 V' + result.publishedVersion : '草稿已保存');
    editor.clear();
    resetIssues();
  }
  const save = useCommandMutation({
    mutationFn: billConversionApi.save,
    onSuccess: (result) => committed(result, false),
  });
  const publish = useCommandMutation({
    mutationFn: billConversionApi.publish,
    onSuccess: (result) => committed(result, true),
  });
  const validate = useCommandMutation({
    mutationFn: billConversionApi.validate,
    onSuccess: (items) => {
      setIssues(items);
      setFocus(items[0]);
      if (!items.length) feedback.success('配置校验通过');
    },
  });
  const commanding = save.isPending || publish.isPending || validate.isPending;
  const transfer = useRuleFile({
    form,
    application: workspaceApp,
    objects: directory.objects,
    allowed: editable && can(permissions.validate),
    creating: isAddNew,
    blocked: commanding || loading || !!error || editor.loading,
    ready,
    rule: design?.rule,
    apply: ({ number, name, source, target, rule }) => {
      const pair = { source, target };
      form.current?.setFieldsValue({ number, name, ...pair });
      editor.select(pair);
      updateDesign({ ...pair, rule });
      setProbes([]);
    },
  });
  const busy = commanding || transfer.pending;
  const group = useWorkspaceGroup(isAddNew ? props.context : undefined, busy || !editable);
  const canSimulate = ready && can(permissions.simulate) && can(permissions.sourcePage) && !!orgId;
  if (simulationOrg && (!canSimulate || simulationOrg !== orgId)) setSimulationOrg(undefined);
  if (rebind && !stale) setRebind(false);
  if (savedWithoutDetail) return null;
  return (
    <>
      <EditPage
        title={detail?.name ?? '新增转换规则'}
        access={billConversionAccess}
        operationType={editable ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
        editable={editable}
        closeGuard={{ appNumber, tabKey }}
        snapshot={snapshot}
        dirtyRevision={editor.revision}
        initialValues={initial}
        loading={loading}
        error={error}
        onRetry={refresh}
        onExit={exit}
        onFormReady={(instance) => {
          form.current = instance;
          return () => {
            form.current = null;
          };
        }}
        onValuesChange={(changed, values) => {
          if ('source' in changed || 'target' in changed) editor.select(values);
        }}
        saving={busy}
        saveBlocked={!ready}
        onSave={async (values) => {
          if (!design || !ready) return false;
          await save.mutateAsync({
            id: detail?.id,
            version: detail?.version,
            number: String(values.number),
            name: String(values.name).trim(),
            rule: design.rule,
            workspaceGroupId: group.id,
          });
        }}
        headerActions={[
          {
            key: 'validate',
            label: '校验',
            permission: permissions.validate,
            disabled: !ready,
            onClick: () => {
              if (design) validate.mutate(design.rule);
            },
          },
          {
            key: 'simulate',
            label: '试算',
            permission: permissions.simulate,
            disabled: !canSimulate,
            onClick: () => setSimulationOrg(orgId),
          },
          { builtin: 'save' },
          {
            key: 'publish',
            label: '发布',
            permission: permissions.publish,
            disabled:
              !ready ||
              !detail ||
              snapshot.editing ||
              (!detail.changed && !!detail.publishedVersion),
            onClick: () => {
              if (!detail) return;
              void confirm({
                type: 'normal',
                title: '确认发布转换规则？',
                description: detail.name + '（' + detail.number + '）',
                confirmText: '发布',
                onConfirm: () => publish.mutateAsync({ id: detail.id, version: detail.version }),
              });
            },
          },
          ...transfer.actions,
          { builtin: 'exit' },
        ]}
        sections={[
          {
            ...editFormSection(
              'basic',
              '基本信息',
              ruleFields(directory.objects, !isAddNew, !!design || !isAddNew, workspaceApp),
            ),
            extra: (fieldsEditable) => (
              <Flex gap="small" align="center">
                {group.choice}
                {detail && (
                  <Tag>
                    {detail.publishedVersion ? '已发布 V' + detail.publishedVersion : '未发布'}
                  </Tag>
                )}
                {detail?.changed && !!detail.publishedVersion && (
                  <Tag color="processing">草稿有修改</Tag>
                )}
                {design && (
                  <span>
                    源单据 V{design.source.version}　目标单据 V{design.target.version}
                  </span>
                )}
                {design && isAddNew && fieldsEditable && (
                  <Button type="link" size="small" onClick={resetPair}>
                    重选单据
                  </Button>
                )}
                <Button type="link" size="small" disabled={busy} onClick={refresh}>
                  刷新依赖
                </Button>
              </Flex>
            ),
          },
          {
            key: 'rule',
            label: '转换设置',
            collapsible: false,
            content: (fieldsEditable) => (
              <Flex vertical gap="middle">
                {detail?.changed && detail.publishedVersion > 0 && (
                  <DraftRecovery
                    saved={detail}
                    dirty={editor.revision > 0 || snapshot.editing}
                    disabled={busy || snapshot.changed}
                    read={async (signal) => {
                      const fresh = await billConversionApi.detail(detail.id, signal);
                      return {
                        version: fresh.version,
                        publishedVersion: fresh.publishedVersion,
                        definition: {
                          number: fresh.number,
                          name: fresh.name,
                          rule: fresh.rule,
                          source: fresh.sourceSnapshot,
                          target: fresh.targetSnapshot,
                        },
                        released: fresh.released,
                      };
                    }}
                    restore={
                      fieldsEditable && editable
                        ? ({ name, source: originalSource, target: originalTarget, rule }) => {
                            form.current?.setFieldsValue({
                              name,
                              source: originalSource,
                              target: originalTarget,
                            });
                            updateDesign({ source: originalSource, target: originalTarget, rule });
                            setProbes([]);
                          }
                        : undefined
                    }
                  />
                )}
                {editor.error ? (
                  <Alert
                    showIcon
                    type="error"
                    title={<RequestErrorDescription error={editor.error} />}
                  />
                ) : unavailable ? (
                  <Alert
                    showIcon
                    type="error"
                    title="对象已停用或不再支持转换，请恢复后刷新依赖。"
                  />
                ) : stale ? (
                  <Alert
                    showIcon
                    type="warning"
                    title="业务对象已升级，请核对差异后更新版本。"
                    action={
                      <Button
                        disabled={!fieldsEditable || snapshot.changed || !can(permissions.validate)}
                        onClick={() => setRebind(true)}
                      >
                        核对差异
                      </Button>
                    }
                  />
                ) : null}
                {design && !error ? (
                  <>
                    <RuleIssues
                      issues={issues}
                      source={design.source}
                      target={design.target}
                      onFocus={setFocus}
                    />
                    <RuleSettings
                      key={[
                        design.source.objectKey,
                        design.source.version,
                        design.target.objectKey,
                        design.target.version,
                      ].join(':')}
                      expectedOrgId={orgId ?? ''}
                      value={design.rule}
                      source={design.source}
                      target={design.target}
                      disabled={!fieldsEditable || !ready}
                      onChange={(rule) => updateDesign({ ...design, rule })}
                      probes={probes}
                      onProbesChange={setProbes}
                      catalog={catalog.data ?? []}
                      issues={issues}
                      focus={focus}
                    />
                  </>
                ) : editor.loading ? (
                  <Spin />
                ) : (
                  <Empty
                    image={Empty.PRESENTED_IMAGE_SIMPLE}
                    description="选择源单据和目标单据后配置转换规则"
                  />
                )}
              </Flex>
            ),
          },
        ]}
      />
      {transfer.input}
      {rebind && editable && !snapshot.changed && !error && design && source && target && (
        <RebindModal
          design={design}
          source={source}
          target={target}
          onCancel={() => setRebind(false)}
          onConfirm={(next) => {
            form.current?.setFieldsValue({ source: next.source, target: next.target });
            updateDesign(next);
            setRebind(false);
            validate.mutate(next.rule);
          }}
        />
      )}
      {canSimulate && design && orgId && (
        <SimulationDialog
          key={orgId + ':' + design.source.objectKey + ':' + design.source.version}
          open={simulationOrg === orgId}
          design={design}
          orgId={orgId}
          probes={probes}
          onClose={() => setSimulationOrg(undefined)}
          onFocus={setFocus}
        />
      )}
    </>
  );
}
