import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useId, useState } from 'react';
import {
  Button,
  Form,
  Input,
  InputNumber,
  Pagination,
  Select,
  Space,
  Switch,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import type { PageComponentProps } from '@/domain/common/page/types';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import AppModal from '@/domain/common/component/AppModal';
import RefSelector from '@/domain/common/component/RefSelector';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { monitorAlertApi } from './api';
import { monitorAlertQueryKeys as keys } from './queryKeys';
import { monitorAlertAccess } from './permissions';
import type { AlertIncidentFilters, AlertRule, UserRef } from './types';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { DATE_FORMAT } from '@/domain/common/component/beijingTime';
import IncidentDetail from './IncidentDetail';
import { scopeLabels, severityColor, statusLabels, severityLabels, optionsFor } from './labels';
import './monitorAlert.css';

interface RuleFormValues {
  enabled: boolean;
  severity: string;
  threshold: number;
  durationSeconds: number;
  recoveryThreshold?: number;
  repeatIntervalSeconds: number;
  emailEnabled: boolean;
  recipientUsers: UserRef[];
  description?: string;
}
const displayValue = (rule: AlertRule | undefined, value?: number) =>
  value == null
    ? undefined
    : rule?.valueKind === 'RATIO'
      ? Number((value * 100).toFixed(4))
      : value;
const persistedValue = (rule: AlertRule, value?: number) =>
  value == null ? undefined : rule.valueKind === 'RATIO' ? Number((value / 100).toFixed(6)) : value;
export default function MonitorAlertPage(props: PageComponentProps) {
  return <AlertContent key={props.context?.revision} {...props} />;
}

function AlertContent({ active, appNumber, context }: PageComponentProps) {
  const [detailId, setDetailId] = useState(context?.incidentId);
  const [editing, setEditing] = useState<AlertRule>();
  const [filters, setFilters] = useState<AlertIncidentFilters>(
    context?.status === 'ACTIVE' ? { status: 'ACTIVE' } : {},
  );
  const formId = useId();
  const [selectedRuleIds, setSelectedRuleIds] = useState<React.Key[]>([]);
  const queryClient = useQueryClient();
  const { can } = usePermissionAccess(monitorAlertAccess.prefix);
  const recipientSelector = useUserRefSelector({
    multiple: true,
    includeUnassigned: true,
    title: '选择告警邮件接收人',
  });
  const rules = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: keys.rules(),
    queryFn: monitorAlertApi.rules,
    enabled: active,
  });
  const ruleError = getBlockingQueryError(rules);
  const canManage = can(monitorAlertAccess.permissions.manage);
  const incidents = useListPageQuery({
    queryKey: keys.incidents(filters),
    queryFn: (params) => monitorAlertApi.incidents({ ...params, ...filters }),
    enabled: active,
  });
  const incidentError = getBlockingQueryError(incidents.query);
  const filterBy = (change: AlertIncidentFilters) => {
    setFilters((current) => ({ ...current, ...change }));
    incidents.resetPage();
  };
  const save = useCommandMutation({
    mutationFn: monitorAlertApi.saveRule,
    successMessage: '告警规则已保存',
    onSuccess: async () => {
      setEditing(undefined);
      // 事件关联当前规则的严重程度，规则保存后按原筛选条件重新查询。
      await queryClient.invalidateQueries({ queryKey: keys.all }, { throwOnError: true });
    },
  });
  const submit = (values: RuleFormValues) => {
    if (!editing || save.isPending || !canManage || ruleError) return;
    save.mutate({
      id: editing.id,
      version: editing.version,
      enabled: values.enabled,
      severity: values.severity,
      threshold: persistedValue(editing, values.threshold)!,
      durationSeconds: values.durationSeconds,
      recoveryThreshold: persistedValue(editing, values.recoveryThreshold),
      repeatIntervalSeconds: values.repeatIntervalSeconds,
      emailEnabled: values.emailEnabled,
      recipientUserIds: (values.recipientUsers ?? []).map((item) => item.id),
      description: values.description,
    });
  };
  const selectedRule =
    selectedRuleIds.length === 1
      ? rules.data?.find((rule) => rule.id === selectedRuleIds[0])
      : undefined;
  return (
    <EditPageShell
      title="监控告警"
      loading={rules.isLoading}
      error={ruleError}
      onRetry={() => {
        if (rules.isEnabled) void rules.refetch();
      }}
      actions={
        <Space>
          {canManage && (
            <Button
              type="primary"
              disabled={!selectedRule}
              onClick={() => selectedRule && setEditing(selectedRule)}
            >
              配置规则
            </Button>
          )}
          <Button
            type="primary"
            onClick={() => {
              void rules.refetch();
              incidents.onRefresh();
            }}
          >
            刷新
          </Button>
        </Space>
      }
    >
      <div className="sm-monitor-alert">
        <section>
          <div className="sm-monitor-alert-title">
            <Typography.Title level={5}>告警规则</Typography.Title>
            <Typography.Text type="secondary">共 {rules.data?.length ?? 0} 条</Typography.Text>
          </div>
          <Table
            size="small"
            pagination={false}
            rowKey="id"
            scroll={{ x: 840 }}
            dataSource={rules.data ?? []}
            rowSelection={
              canManage
                ? {
                    selectedRowKeys: selectedRuleIds,
                    onChange: setSelectedRuleIds,
                  }
                : undefined
            }
            columns={[
              { ellipsis: true, title: '规则', dataIndex: 'name' },
              {
                ellipsis: true,
                title: '对象',
                dataIndex: 'scopeType',
                width: 80,
                render: (value: string) => scopeLabels[value],
              },
              {
                ellipsis: true,
                title: '级别',
                dataIndex: 'severity',
                width: 78,
                render: (value: string) => (
                  <Tag color={severityColor[value]}>{severityLabels[value]}</Tag>
                ),
              },
              {
                ellipsis: true,
                title: '触发 / 恢复阈值',
                width: 148,
                render: (_, rule) =>
                  `${displayValue(rule, rule.threshold)} / ${displayValue(rule, rule.recoveryThreshold) ?? '-'} ${rule.displayUnit}`,
              },
              {
                ellipsis: true,
                title: '持续时间',
                dataIndex: 'durationSeconds',
                width: 86,
                render: (value: number) => `${value}s`,
              },
              {
                ellipsis: true,
                title: '邮件',
                dataIndex: 'emailEnabled',
                width: 80,
                render: (value: boolean) => (
                  <Tag color={value ? 'success' : 'default'}>{value ? '启用' : '关闭'}</Tag>
                ),
              },
              {
                ellipsis: true,
                title: '接收人数',
                width: 80,
                render: (_, rule) => rule.recipientUsers?.length ?? 0,
              },
              {
                ellipsis: true,
                title: '状态',
                dataIndex: 'enabled',
                width: 80,
                render: (value: boolean) => (
                  <Tag color={value ? 'success' : 'default'}>{value ? '启用' : '停用'}</Tag>
                ),
              },
            ]}
          />
        </section>
        <section>
          <div className="sm-monitor-alert-title">
            <Typography.Title level={5}>告警事件</Typography.Title>
            {!incidentError && (
              <Pagination
                current={incidents.pageNum}
                pageSize={incidents.pageSize}
                total={incidents.total}
                size="small"
                showSizeChanger
                showLessItems
                showQuickJumper
                showTotal={(total) => `共 ${total} 条`}
                onChange={incidents.onPageChange}
              />
            )}
          </div>
          <div className="sm-monitor-incident-filters">
            <Select
              aria-label="事件状态"
              allowClear
              placeholder="事件状态"
              value={filters.status}
              options={optionsFor({ ACTIVE: '全部活动事件', ...statusLabels })}
              onChange={(value) => filterBy({ status: value })}
            />
            <Select
              aria-label="告警级别"
              allowClear
              placeholder="告警级别"
              value={filters.severity}
              options={optionsFor(severityLabels)}
              onChange={(value) => filterBy({ severity: value })}
            />
            <Select
              aria-label="对象类型"
              allowClear
              placeholder="对象类型"
              value={filters.scopeType}
              options={optionsFor(scopeLabels)}
              onChange={(value) => filterBy({ scopeType: value })}
            />
            <Select
              aria-label="告警规则"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              placeholder="告警规则"
              value={filters.ruleCode}
              options={rules.data?.map((rule) => ({ value: rule.ruleCode, label: rule.name }))}
              onChange={(value) => filterBy({ ruleCode: value })}
            />
            <BeijingDatePicker.RangePicker
              placeholder={['开始日期起', '开始日期止']}
              onChange={(dates) =>
                filterBy({
                  startDate: dates?.[0]?.format(DATE_FORMAT),
                  endDate: dates?.[1]?.format(DATE_FORMAT),
                })
              }
            />
            <Input.Search
              aria-label="精确对象 ID"
              placeholder="精确对象 ID"
              maxLength={100}
              allowClear
              onSearch={(value) => filterBy({ scopeId: value.trim() || undefined })}
            />
            <Input.Search
              aria-label="搜索对象 ID 或摘要"
              placeholder="搜索对象 ID 或摘要"
              allowClear
              onSearch={(value) => incidents.onSearch(value.trim())}
            />
          </div>
          {incidentError ? (
            <RequestErrorState error={incidentError} onRetry={incidents.onRefresh} />
          ) : (
            <Table
              size="small"
              rowKey="id"
              loading={incidents.query.isFetching}
              dataSource={incidents.records}
              pagination={false}
              scroll={{ x: 1030 }}
              columns={[
                { ellipsis: true, title: '开始时间', dataIndex: 'startedAt', width: 158 },
                {
                  ellipsis: true,
                  title: '规则',
                  dataIndex: 'ruleName',
                  width: 180,
                  render: (name: string, item) => (
                    <Button size="small" type="link" onClick={() => setDetailId(item.id)}>
                      {name}
                    </Button>
                  ),
                },
                {
                  ellipsis: true,
                  title: '对象',
                  render: (_, item) => `${scopeLabels[item.scopeType]} / ${item.scopeId}`,
                },
                {
                  ellipsis: true,
                  title: '级别',
                  dataIndex: 'severity',
                  width: 78,
                  render: (value: string) => (
                    <Tag color={severityColor[value]}>{severityLabels[value]}</Tag>
                  ),
                },
                {
                  ellipsis: true,
                  title: '状态',
                  dataIndex: 'status',
                  width: 90,
                  render: (value: string) => (
                    <Tag
                      color={
                        value === 'FIRING'
                          ? 'error'
                          : value === 'RECOVERED'
                            ? 'success'
                            : value === 'CLOSED'
                              ? 'default'
                              : 'warning'
                      }
                    >
                      {statusLabels[value]}
                    </Tag>
                  ),
                },
                {
                  ellipsis: true,
                  title: '最新 / 峰值',
                  width: 150,
                  render: (_, item) => `${item.lastValueDisplay} / ${item.peakValueDisplay}`,
                },
                { ellipsis: true, title: '摘要', dataIndex: 'summary' },
              ]}
            />
          )}
        </section>
      </div>
      {detailId && !incidentError && active && (
        <IncidentDetail
          key={detailId}
          id={detailId}
          appNumber={appNumber}
          rules={rules.data ?? []}
          onClose={() => setDetailId(undefined)}
        />
      )}
      <AppModal
        title={editing ? `告警规则 · ${editing.name}` : '告警规则'}
        open={Boolean(editing) && !ruleError && canManage}
        onCancel={() => {
          if (!save.isPending) setEditing(undefined);
        }}
        closeDisabled={save.isPending}
        width={600}
        footer={
          <>
            <Button disabled={save.isPending} onClick={() => setEditing(undefined)}>
              取消
            </Button>
            <Button type="primary" loading={save.isPending} htmlType="submit" form={formId}>
              保存
            </Button>
          </>
        }
      >
        {editing && (
          <Form<RuleFormValues>
            id={formId}
            scrollToFirstError={{ focus: true }}
            layout="vertical"
            variant="underlined"
            className="sm-edit-form sm-monitor-alert-form"
            disabled={save.isPending}
            initialValues={{
              ...editing,
              threshold: displayValue(editing, Number(editing.threshold)),
              recoveryThreshold: displayValue(
                editing,
                editing.recoveryThreshold == null ? undefined : Number(editing.recoveryThreshold),
              ),
            }}
            onFinish={submit}
          >
            <FormFieldGrid maxColumns={2}>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="enabled"
                  label="启用规则"
                  valuePropName="checked"
                >
                  <Switch />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="severity"
                  label="严重程度"
                  rules={[{ required: true }]}
                >
                  <Select options={optionsFor(severityLabels)} />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="threshold"
                  label="触发阈值"
                  tooltip={
                    <>
                      允许范围 {displayValue(editing, editing.minValue)} ～{' '}
                      {displayValue(editing, editing.maxValue) ?? '不限'} {editing.displayUnit}
                      ，推荐触发值 {displayValue(editing, editing.recommendedThreshold)}{' '}
                      {editing.displayUnit}
                    </>
                  }
                  rules={[{ required: true }]}
                >
                  <InputNumber
                    className="sm-edit-control-full"
                    precision={editing.valueKind === 'RATIO' ? 4 : 6}
                    disabled={save.isPending || editing.valueKind === 'BOOLEAN'}
                    min={displayValue(editing, editing.minValue)}
                    max={displayValue(editing, editing.maxValue)}
                    suffix={editing.displayUnit}
                  />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="recoveryThreshold"
                  label="恢复阈值"
                  dependencies={['threshold']}
                  rules={[
                    ({ getFieldValue }) => ({
                      async validator(_, value?: number) {
                        if (value != null && value >= getFieldValue('threshold')) {
                          throw new Error('恢复阈值必须小于触发阈值');
                        }
                      },
                    }),
                  ]}
                >
                  <InputNumber
                    className="sm-edit-control-full"
                    precision={editing.valueKind === 'RATIO' ? 4 : 6}
                    disabled={save.isPending || editing.valueKind === 'BOOLEAN'}
                    min={displayValue(editing, editing.minValue)}
                    max={displayValue(editing, editing.maxValue)}
                    suffix={editing.displayUnit}
                  />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="durationSeconds"
                  label="持续时间（秒）"
                  rules={[{ required: true }]}
                >
                  <InputNumber className="sm-edit-control-full" precision={0} min={0} max={86400} />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="repeatIntervalSeconds"
                  label="重复通知间隔（秒）"
                  rules={[{ required: true }]}
                >
                  <InputNumber
                    className="sm-edit-control-full"
                    precision={0}
                    min={60}
                    max={604800}
                  />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="emailEnabled"
                  label="邮件通知"
                  valuePropName="checked"
                >
                  <Switch />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell fullWidth>
                <Form.Item
                  className="sm-edit-field-content"
                  name="recipientUsers"
                  label="邮件接收人"
                  dependencies={['enabled', 'emailEnabled']}
                  rules={[
                    ({ getFieldValue }) => ({
                      validator: (_, value) =>
                        getFieldValue('enabled') &&
                        getFieldValue('emailEnabled') &&
                        (!value || value.length === 0)
                          ? Promise.reject(new Error('启用邮件通知时必须选择接收人'))
                          : Promise.resolve(),
                    }),
                  ]}
                >
                  <RefSelector<Record<string, unknown>> {...recipientSelector} />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell fullWidth>
                <Form.Item className="sm-edit-field-content" name="description" label="描述">
                  <Input.TextArea rows={2} maxLength={500} />
                </Form.Item>
              </FormFieldCell>
            </FormFieldGrid>
          </Form>
        )}
      </AppModal>
    </EditPageShell>
  );
}
