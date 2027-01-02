import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Checkbox, Flex, Select, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import RefSelector from '@/domain/common/component/RefSelector';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { openDomainMenu, openMenuItem } from '@/services/navigationService';
import { findMenuEntry } from '@/services/menuNavigation';
import { getUserMenusByAppNumber } from '../../base/menu/api';
import { numberRuleAccess } from '../../base/numberRule/permissions';
import { fileConfigAccess } from '../../base/fileConfig/permissions';
import {
  assignmentOptions,
  useEffectivePermissions,
} from '../../base/user/useEffectivePermissions';
import { roleAccess } from '../../base/role/permissions';
import { userAccess } from '../../base/user/permissions';
import { useUserRefSelector } from '../../base/user/refSelector/useUserRefSelector';
import UserEffectivePermissionModal from '../../base/user/UserEffectivePermissionModal';
import FieldAccessDialog from '../billDesign/FieldAccessDialog';
import PrintTemplates from '../billPrint/PrintTemplates';
import { resolveResource } from '../delivery/resolveResource';
import { appWorkspaceApi } from './api';
import { homeNotice } from './report/homeNotice';
import WorkspaceInitialization from './WorkspaceInitialization';
import { useUserStore } from '@/stores/user';
import { appWorkspaceAccess } from './permissions';
import { workspaceRoot } from './queryKeys';
import {
  outcomes,
  readinessRows,
  reportScenario,
  scenarios,
  summarize,
  withClientChecks,
  type ReadinessRequest,
  type ReadinessItem,
  type ReadinessResult,
  type Scenario,
} from './readiness';
import type { WorkspaceAccess } from './useWorkspaceAccess';

interface Props {
  application: string;
  scope: readonly unknown[];
  active: boolean;
  access: WorkspaceAccess;
  openSection: (section: 'resources' | 'menus' | 'plugins') => void;
}

const locations = {
  APP: '应用设置',
  MENU: '菜单编排',
  USER: '查看权限',
  DESIGN: '对象设计',
  ROLE: '角色管理',
  RESOURCES: '应用资源',
  NUMBER: '编号规则',
  PLUGINS: '插件与脚本',
  INITIALIZE: '资料初始化',
  REPORT: '报表设计',
  RULE: '转换规则',
  PRINT: '打印模板',
  STORAGE: '存储配置',
  NONE: '—',
  HOME: '首页编排',
  FIELD: '字段权限',
};

const management = {
  ROLE: {
    appNumber: 'base',
    menuNumber: 'role',
    componentKey: componentKeys.role,
    access: roleAccess,
  },
  NUMBER: {
    appNumber: 'base',
    menuNumber: 'number_rule',
    componentKey: componentKeys.numberRule,
    access: numberRuleAccess,
  },
};

function PersonSelector({
  value,
  change,
}: {
  value?: { id: string; name: string };
  change: (value?: { id: string; name: string }) => void;
}) {
  const users = useUserRefSelector({ title: '选择检查人员' });
  return (
    <div className="sm-workspace-person">
      <RefSelector
        {...users}
        placeholder={users.modalTitle}
        value={value ?? null}
        onChange={(item) => {
          if (!Array.isArray(item))
            change(item ? { id: String(item.id), name: String(item.name) } : undefined);
        }}
      />
    </div>
  );
}

export default function WorkspaceReadiness({
  application,
  scope,
  active,
  access,
  openSection,
}: Props) {
  const feedback = useOperationFeedback();
  const [scenario, setScenario] = useState<Scenario>('CONFIG');
  const [billKey, setBill] = useState<string>();
  const [reportKey, setReport] = useState<string>();
  const [fieldTarget, setFieldTarget] = useState<ReadinessItem>();
  const [taskKey, setTaskKey] = useState<string>();
  const [source, setSource] = useState<string>();
  const [printTarget, setPrintTarget] = useState<ReadinessItem>();
  const [focused, setFocused] = useState<string>();
  const statistics = reportScenario(scenario);
  const manual = scenario === 'MANUAL';
  const printing = scenario === 'BILL_PRINT' || scenario === 'REPORT_PRINT';
  const selection = statistics ? reportKey : billKey;
  const objectKey = manual ? source : selection;
  const taskName = printing ? '检查模板' : '检查命令';
  const taskPlaceholder = printing ? '全部来源模板' : '选择自定义操作';
  const canReport = access.reports.catalog && access.reports.read;
  const canPrint = access.reports.catalog && access.reports.print;
  const canHome = canReport && access.reports.home;
  const [person, setPerson] = useState<{ id: string; name: string }>();
  const [organization, setOrganization] = useState<string>();
  const [viewUser, setViewUser] = useState(false);
  const [initializing, setInitializing] = useState(false);
  const currentOrg = useUserStore((state) => state.userInfo?.currentOrgId);
  const canInitialize = !!currentOrg && access.initialize;
  const [exceptions, setExceptions] = useState(false);
  const [request, setRequest] = useState<ReadinessRequest>({ application, scenario: 'CONFIG' });
  const [choices, setChoices] = useState<Pick<ReadinessResult, 'objects' | 'reports' | 'tasks'>>({
    objects: [],
    reports: [],
  });
  const permission = usePermissionAccess(userAccess.prefix);
  const role = usePermissionAccess(roleAccess.prefix);
  const number = usePermissionAccess(numberRuleAccess.prefix);
  const storage = usePermissionAccess(fileConfigAccess.prefix);
  const canInspectStorage = storage.can(fileConfigAccess.permissions.detail);
  const navigation = useRef<AbortController | null>(null);
  const personnel =
    scenario !== 'CONFIG' && permission.can(userAccess.permissions.effectivePermissions);
  const userId = personnel ? person?.id : undefined;
  const assignments = useEffectivePermissions(userId, undefined, active);
  const options = assignments.data ? assignmentOptions(assignments.data) : [];
  // 显式指定的任职撤销后不改查其他组织，要求用户重新选择。
  const orgId = userId
    ? options.find(({ value }) => value === (organization ?? assignments.data?.orgId))?.value
    : undefined;
  const dirty =
    request.objectKey !== objectKey ||
    request.taskKey !== taskKey ||
    request.scenario !== scenario ||
    request.userId !== userId ||
    request.orgId !== orgId;
  const result = useQuery({
    queryKey: [...workspaceRoot, 'readiness', scope, canInspectStorage, request],
    queryFn: ({ signal }) => appWorkspaceApi.readiness(request, signal),
    select: withClientChecks,
    enabled: active && !dirty,
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
    retry: false,
  });
  const report = !dirty && !result.error ? result.data : undefined;
  // 切换检查条件或开始复检即使尚未提交新请求，也不能迟到地打开上一份结论的设计器。
  useEffect(() => () => navigation.current?.abort(), [active, report, result.isFetching]);
  const needsObject = !manual && scenario !== 'CONFIG' && scenario !== 'HOME' && !objectKey;
  const needsTask = (manual || scenario === 'COMMAND') && !taskKey;
  const blocked = needsObject || needsTask || (!!userId && !orgId);
  const catalog = result.data ?? choices;
  const tasks = (catalog.tasks ?? []).filter(
    (item) => item.scenario === scenario && (manual || objectKey === item.source),
  );
  async function retry() {
    if (userId) {
      // 检查失败时任职可能已变化。先刷新选择范围，不能一直重放失效的组织。
      const updated = await assignments.refetch();
      if (updated.error || !updated.data?.assignments.some((item) => item.orgId === orgId)) return;
      if (!organization && updated.data.orgId !== orgId) return;
    }
    inspect();
  }
  function inspect() {
    if (blocked) return;
    if (dirty) {
      // 新条件检查失败时仍允许重新选单，不沿用上一份检查结论。
      setFocused(undefined);
      if (result.data)
        setChoices({
          objects: result.data.objects,
          reports: result.data.reports,
          tasks: result.data.tasks,
        });
      setRequest({ application, scenario, objectKey, taskKey, userId, orgId });
    } else void result.refetch();
  }
  function beginNavigation() {
    navigation.current?.abort();
    const controller = new AbortController();
    navigation.current = controller;
    return controller.signal;
  }
  async function openStorage() {
    const signal = beginNavigation();
    try {
      // 存储配置是独立设置页，按当前有权菜单打开，不构造列表页入口。
      const menu = await getUserMenusByAppNumber('base');
      if (signal.aborted) return;
      const target = findMenuEntry(menu.routes ?? [], 'file_config');
      if (target?.component !== 'sys/base/file-config' || target.targetType !== 'INTERNAL_PAGE') {
        feedback.warning('未找到有权打开的存储配置入口');
        return;
      }
      const response = await openMenuItem('base', target);
      if (response.status === 'failed') feedback.fromError(response.error, '打开存储配置失败');
      if (response.status === 'capacity-exceeded') feedback.warning('请先关闭部分页面');
    } catch (failure) {
      if (!signal.aborted) feedback.fromError(failure, '打开存储配置失败');
    }
  }
  function action(item: ReadinessItem) {
    const target = item.location;
    if (target === 'STORAGE' && storage.can(fileConfigAccess.permissions.detail))
      return () => void openStorage();
    if (target === 'PRINT' && canPrint && item.version) return () => setPrintTarget(item);
    const kind = target === 'DESIGN' || target === 'FIELD' ? 'BILL' : target;
    if (item.version && (kind === 'RULE' || kind === 'BILL' || kind === 'REPORT')) {
      if (target === 'FIELD' ? !access.fieldAccess : !access.canOpen(kind)) return;
      return () => {
        const signal = beginNavigation();
        // 跨应用下推的目标和字段归目标应用维护，不能使用来源应用查找同名资源。
        const owner =
          kind === 'RULE' ? application : item.code.slice(0, item.code.lastIndexOf('.'));
        void resolveResource(owner, kind, item.code, item.version, signal)
          .then((resource) => {
            if (signal.aborted) return;
            if (target === 'FIELD' && access.inspect(resource)) return setFieldTarget(item);
            if (access.detail(resource)) access.navigation.open(resource, undefined, item.binding);
            else feedback.warning('当前无权打开该资源');
          })
          .catch((error) => {
            if (!signal.aborted) feedback.fromError(error, '请返回原任务重新核对');
          });
      };
    }
    if (target === 'REPORT' && canReport) {
      const published = catalog.reports.find((entry) => entry.key === item.code);
      if (published) return () => access.navigation.openReport(application, published.designId);
    }
    if (target === 'HOME' && canHome) return () => access.navigation.home(application);
    if (target === 'FIELD' && access.fieldAccess) return () => setFieldTarget(item);
    if (target === 'DESIGN' && access.designDetail)
      return () => access.navigation.openDesign(item.code);
    if (target === 'USER' && userId && orgId) return () => setViewUser(true);
    if (target === 'MENU') return () => openSection('menus');
    if (target === 'INITIALIZE' && canInitialize && (!orgId || orgId === currentOrg))
      return () => setInitializing(true);
    if (target === 'RESOURCES') return () => openSection('resources');
    if (target === 'PLUGINS' && access.relations) return () => openSection('plugins');
    if (
      (target === 'NUMBER' && number.can(numberRuleAccess.permissions.list)) ||
      (target === 'ROLE' && role.can(roleAccess.permissions.list))
    ) {
      return () =>
        void openDomainMenu(management[target], {
          context: target === 'NUMBER' ? { featureKey: item.code.replaceAll('.', '/') } : {},
        }).then((response) => {
          if (response.status === 'failed') feedback.fromError(response.error, '打开维护页失败');
          if (response.status === 'capacity-exceeded') feedback.warning('请先关闭部分页面');
        });
    }
  }
  type Row = ReturnType<typeof readinessRows>[number];
  const columns: ColumnsType<Row> = [
    {
      title: '结果',
      dataIndex: 'status',
      width: 84,
      ellipsis: true,
      render: (status: ReadinessItem['status']) => (
        <Tag color={outcomes[status].color}>{outcomes[status].label}</Tag>
      ),
    },
    { title: '检查项', dataIndex: 'check', width: 112, ellipsis: true },
    { title: '名称', dataIndex: 'name', width: 138, ellipsis: true },
    { title: '编码', dataIndex: 'code', width: 184, ellipsis: true },
    { title: '版本', dataIndex: 'version', width: 72, ellipsis: true },
    { title: '配置位置', dataIndex: 'path', width: 202, ellipsis: true },
    { title: '判断依据', dataIndex: 'reason', width: 340, ellipsis: true },
    {
      title: '处理位置',
      dataIndex: 'location',
      width: 112,
      ellipsis: true,
      render: (_value, item) => {
        const click = action(item);
        const label = locations[item.location];
        return click ? (
          <Button
            size="small"
            type="link"
            onClick={() => {
              navigation.current?.abort();
              setFocused(item.rowKey);
              click();
            }}
          >
            {label}
          </Button>
        ) : (
          label
        );
      },
    },
  ];
  const rows = readinessRows(report?.items ?? []).filter(
    (item) => !exceptions || item.status !== 'PASS',
  );
  const pending = result.isFetching || (!!userId && assignments.isFetching);
  const issue = !dirty ? result.error : null;
  function checkNotice() {
    if (report)
      return summarize(
        report,
        report.items.some((item) => item.location === 'HOME') ? homeNotice(application) : undefined,
      );
    if (needsObject)
      return {
        key: 'choose',
        title: statistics ? '请选择要核对的报表' : '请选择要核对的单据或资料',
      };
    if (needsTask)
      return {
        key: 'task',
        title: manual ? '请选择已发布的转换规则' : '请选择该单据的自定义操作',
      };
    if (blocked) return { key: 'org', title: '请核对该人员的有效任职组织' };
    if (dirty) return { key: 'changed', title: '检查条件已变更，请重新检查' };
  }
  function objectPlaceholder() {
    if (scenario === 'HOME') return '全部已发布卡片';
    if (scenario === 'CONFIG') return '全部已发布对象';
    return statistics ? '选择报表' : '选择单据或资料';
  }
  return (
    <>
      <ListPage<Row>
        title="投用检查"
        access={appWorkspaceAccess}
        loading={pending}
        error={assignments.error ?? issue}
        onRetry={() => void retry()}
        toolbarContext={
          <Flex gap={8} align="center" wrap>
            <Select
              aria-label="检查场景"
              className="sm-workspace-scenario"
              virtual={false}
              value={scenario}
              options={Object.entries(scenarios)
                .filter(([value]) => {
                  if (value === 'HOME') return canHome;
                  if (value === 'BILL_PRINT') return canPrint;
                  if (value === 'REPORT_PRINT') return canReport && canPrint;
                  if (value === 'MANUAL') return access.inspectManual;
                  if (reportScenario(value)) return canReport;
                  return true;
                })
                .map(([value, label]) => ({ value, label }))}
              onChange={(next) => {
                setScenario(next);
                setTaskKey(undefined);
                setSource(undefined);
              }}
            />
            {!manual && (
              <Select
                aria-label={statistics ? '检查报表' : '检查对象'}
                className="sm-workspace-application"
                allowClear
                showSearch={{ optionFilterProp: 'search' }}
                placeholder={objectPlaceholder()}
                value={objectKey}
                onChange={(next) => {
                  if (statistics) setReport(next);
                  else setBill(next);
                  setTaskKey(undefined);
                }}
                options={(statistics ? catalog.reports : catalog.objects).map(({ name, key }) => ({
                  value: key,
                  label: name,
                  search: name + ' ' + key,
                }))}
                optionRender={({ data }) => (
                  <Flex gap={8}>
                    <span>{data.label}</span>
                    <span>{data.value}</span>
                  </Flex>
                )}
                popupMatchSelectWidth={360}
              />
            )}
            {(manual || scenario === 'COMMAND' || printing) && (
              <Select
                aria-label={manual ? '检查规则' : taskName}
                className="sm-workspace-application"
                showSearch={{ optionFilterProp: 'search' }}
                allowClear
                placeholder={manual ? '选择转换规则' : taskPlaceholder}
                value={taskKey}
                disabled={!manual && !objectKey}
                options={tasks.map((task) => ({
                  value: task.key,
                  label: task.name,
                  search: task.name + ' ' + task.key,
                }))}
                optionRender={({ data }) => (
                  <Flex gap={8}>
                    <span>{data.label}</span>
                    <span>{data.value}</span>
                  </Flex>
                )}
                onChange={(key) => {
                  setTaskKey(key);
                  if (manual) setSource(tasks.find((task) => task.key === key)?.source);
                }}
                popupMatchSelectWidth={360}
              />
            )}
            {personnel && (
              <>
                <PersonSelector
                  value={person}
                  change={(selected) => {
                    setPerson(selected);
                    setOrganization(undefined);
                  }}
                />
                <Select
                  aria-label="任职组织"
                  className="sm-workspace-org"
                  placeholder="任职组织"
                  value={orgId ?? undefined}
                  loading={assignments.isFetching}
                  disabled={!userId}
                  options={options}
                  onChange={setOrganization}
                  popupMatchSelectWidth={320}
                />
              </>
            )}
          </Flex>
        }
        toolbarActions={[
          {
            key: 'inspect',
            label: report ? '复检' : '检查',
            disabled: pending || blocked,
            onClick: report ? retry : inspect,
          },
          ...(canInitialize
            ? [
                {
                  key: 'initialize',
                  label: '资料初始化',
                  disabled: pending || (!!orgId && orgId !== currentOrg),
                  onClick: () => setInitializing(true),
                },
              ]
            : []),
        ]}
        toolbarExtra={
          <Checkbox checked={exceptions} onChange={(event) => setExceptions(event.target.checked)}>
            仅看问题
          </Checkbox>
        }
        tableNotice={checkNotice()}
        dataSource={rows}
        total={rows.length}
        columns={columns}
        rowKey="rowKey"
        selectMode="radio"
        selectedRowKeys={focused ? [focused] : []}
        onSelectChange={(keys) => setFocused(keys.length ? String(keys[0]) : undefined)}
        showPagination={false}
      />
      {printTarget && canPrint && (
        <PrintTemplates
          application={application}
          target={{ key: printTarget.code, publishedVersion: printTarget.version }}
          access={access.reports}
          onClose={() => setPrintTarget(undefined)}
        />
      )}
      {initializing && canInitialize && currentOrg && (
        <WorkspaceInitialization
          key={JSON.stringify([application, currentOrg, scope])}
          application={application}
          scope={scope}
          orgId={currentOrg}
          onClose={() => setInitializing(false)}
        />
      )}
      {fieldTarget && access.fieldAccess && (
        <FieldAccessDialog
          objectKey={fieldTarget.code}
          name={fieldTarget.name}
          canSave={access.saveFieldAccess}
          close={() => setFieldTarget(undefined)}
        />
      )}
      {viewUser && userId && (
        <UserEffectivePermissionModal
          userId={userId}
          orgId={orgId}
          onClose={() => setViewUser(false)}
        />
      )}
    </>
  );
}
