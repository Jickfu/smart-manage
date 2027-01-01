import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Checkbox, Flex, Select, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import RefSelector from '@/domain/common/component/RefSelector';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { openDomainMenu } from '@/services/navigationService';
import { numberRuleAccess } from '../../base/numberRule/permissions';
import {
  assignmentOptions,
  useEffectivePermissions,
} from '../../base/user/useEffectivePermissions';
import { roleAccess } from '../../base/role/permissions';
import { userAccess } from '../../base/user/permissions';
import { useUserRefSelector } from '../../base/user/refSelector/useUserRefSelector';
import UserEffectivePermissionModal from '../../base/user/UserEffectivePermissionModal';
import FieldAccessDialog from '../billDesign/FieldAccessDialog';
import { appWorkspaceApi } from './api';
import { homeNotice } from './report/homeNotice';
import WorkspaceInitialization from './WorkspaceInitialization';
import { useUserStore } from '@/stores/user';
import { appWorkspaceAccess } from './permissions';
import { workspaceRoot } from './queryKeys';
import {
  outcomes,
  scenarios,
  summarize,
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
  const statistics = scenario === 'REPORT' || scenario === 'DRILL' || scenario === 'HOME';
  const objectKey = statistics ? reportKey : billKey;
  const canReport = access.reports.catalog && access.reports.read;
  const canHome = canReport && access.reports.home;
  const [person, setPerson] = useState<{ id: string; name: string }>();
  const [organization, setOrganization] = useState<string>();
  const [viewUser, setViewUser] = useState(false);
  const [initializing, setInitializing] = useState(false);
  const currentOrg = useUserStore((state) => state.userInfo?.currentOrgId);
  const canInitialize = !!currentOrg && access.initialize;
  const [exceptions, setExceptions] = useState(false);
  const [request, setRequest] = useState<ReadinessRequest>({ application, scenario: 'CONFIG' });
  const [choices, setChoices] = useState<Pick<ReadinessResult, 'objects' | 'reports'>>({
    objects: [],
    reports: [],
  });
  const permission = usePermissionAccess(userAccess.prefix);
  const role = usePermissionAccess(roleAccess.prefix);
  const number = usePermissionAccess(numberRuleAccess.prefix);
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
    request.scenario !== scenario ||
    request.userId !== userId ||
    request.orgId !== orgId;
  const result = useQuery({
    queryKey: [...workspaceRoot, 'readiness', scope, request],
    queryFn: ({ signal }) => appWorkspaceApi.readiness(request, signal),
    enabled: active && !dirty,
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
    retry: false,
  });
  const report = !dirty && !result.error ? result.data : undefined;
  const needsObject = scenario !== 'CONFIG' && scenario !== 'HOME' && !objectKey;
  const blocked = needsObject || (!!userId && !orgId);
  const catalog = result.data ?? choices;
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
      if (result.data) setChoices({ objects: result.data.objects, reports: result.data.reports });
      setRequest({ application, scenario, objectKey, userId, orgId });
    } else void result.refetch();
  }
  function action(item: ReadinessItem) {
    const target = item.location;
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
  const columns: ColumnsType<ReadinessItem> = [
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
          <Button size="small" type="link" onClick={click}>
            {label}
          </Button>
        ) : (
          label
        );
      },
    },
  ];
  const rows = (report?.items ?? [])
    .map((item, index) => ({ ...item, rowKey: String(index) }))
    .filter((item) => !exceptions || item.status !== 'PASS');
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
      <ListPage<ReadinessItem>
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
              value={scenario}
              options={Object.entries(scenarios)
                .filter(([value]) => {
                  if (value === 'HOME') return canHome;
                  if (value === 'REPORT' || value === 'DRILL') return canReport;
                  return true;
                })
                .map(([value, label]) => ({ value, label }))}
              onChange={setScenario}
            />
            <Select
              aria-label={statistics ? '检查报表' : '检查对象'}
              className="sm-workspace-application"
              allowClear
              showSearch={{ optionFilterProp: 'search' }}
              placeholder={objectPlaceholder()}
              value={objectKey}
              onChange={statistics ? setReport : setBill}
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
        showPagination={false}
      />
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
