import { useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Checkbox,
  Flex,
  Form,
  Input,
  InputNumber,
  Radio,
  Table,
  Tag,
} from 'antd';
import RefSelector from '@/domain/common/component/RefSelector';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useAvailableOrgRefSelector } from '@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector';
import { useReviewEditor } from '@/domain/sys/development/appSolution/review/reviewContext';
import type { Route, LocalRoute } from '@/domain/sys/development/appSolution/review/types';
import ConditionEditor from '../../design/ConditionEditor';
import {
  availableFields,
  availableDetails,
  parseCondition,
  previewCondition,
} from '../../design/model';
import type { BusinessFields } from '../../design/types';

function conditionOf(value?: string | null) {
  if (!value?.trim()) return undefined;
  try {
    return parseCondition(value);
  } catch {
    return null;
  }
}

export function Routes({ fields, flow }: { fields: BusinessFields; flow: string }) {
  const { review, settings, disabled, change } = useReviewEditor();
  const [names, setNames] = useState<Record<string, string>>({});
  const org = useAvailableOrgRefSelector('选择适用组织');
  const current = review.bindings.filter((binding) => binding.business === fields.key);
  const routes = settings.routes;
  const head = availableFields(fields);
  const details = availableDetails(fields);
  function orgName(id: string) {
    return review.orgNames[id] ?? names[id] ?? id;
  }
  function add(existing?: Route) {
    // 调整本地方案时先完整沿用原组织、条件与优先级，只显式切换用户选择的流程。
    const route: Route = existing
      ? { ...existing, flow }
      : { flow, name: '', scope: 'ORG', includeChildren: false, priority: 100 };
    change({ routes: [...routes, route] });
  }
  return (
    <Flex vertical gap="small">
      {current.length > 0 && (
        <Table<LocalRoute>
          rowKey={(item) => item.route.bindingId!}
          size="small"
          tableLayout="fixed"
          pagination={false}
          dataSource={current}
          columns={[
            {
              title: '本地适用方案',
              render: (_value, { route, enabled, publishedVersion }) => (
                <>
                  {route.name} <Tag>{enabled ? '已启用' : '已停用'}</Tag>
                  <div className="sm-wf-hint">
                    {route.flow} V{publishedVersion} · 修订 {route.bindingVersion}
                  </div>
                </>
              ),
            },
            {
              title: '适用组织',
              width: 188,
              render: (_value, { route }) =>
                route.scope === 'ALL'
                  ? '全部组织'
                  : route.orgId
                    ? orgName(route.orgId) + (route.includeChildren ? '（含下级）' : '')
                    : '未指定',
            },
            {
              title: '启动条件',
              width: 248,
              render: (_value, { route }) => {
                const condition = conditionOf(route.condition);
                return condition === null
                  ? '条件格式无效'
                  : previewCondition(condition, head, details);
              },
            },
            { title: '优先级', width: 84, render: (_value, item) => item.route.priority },
            {
              title: '拟调整',
              width: 138,
              render: (_value, { route }) => {
                const selected = routes.find((item) => item.bindingId === route.bindingId);
                if (selected) return '拟切换至 ' + selected.flow;
                return (
                  <Button
                    size="small"
                    type="link"
                    disabled={disabled || routes.length >= 100}
                    onClick={() => add(route)}
                  >
                    沿用并切换
                  </Button>
                );
              },
            },
          ]}
        />
      )}
      <div className="sm-wf-section">
        <span>拟启用的适用方案</span>
        <EditSectionActionButton disabled={disabled || routes.length >= 100} onClick={() => add()}>
          新增适用方案
        </EditSectionActionButton>
      </div>
      {!routes.some((route) => route.flow === flow) && (
        <Alert
          type="info"
          title="请配置适用范围、优先级及启动条件。未选择的本地方案保持原状。"
          showIcon
        />
      )}
      {routes.map((route, index) => {
        if (route.flow !== flow) return null;
        const condition = conditionOf(route.condition);
        function update(patch: Partial<Route>) {
          change({
            routes: routes.map((item, position) =>
              position === index ? { ...item, ...patch } : item,
            ),
          });
        }
        return (
          <Card
            size="small"
            key={index}
            title={
              route.bindingId ? '切换本地方案 · 原修订 ' + route.bindingVersion : '新建适用方案'
            }
            extra={
              <EditSectionActionButton
                danger
                disabled={disabled}
                onClick={() =>
                  change({ routes: routes.filter((_item, position) => position !== index) })
                }
              >
                移除
              </EditSectionActionButton>
            }
          >
            <Form
              className="sm-edit-form"
              layout="vertical"
              variant="underlined"
              component="div"
              disabled={disabled}
            >
              <FormFieldGrid>
                <FormFieldCell>
                  <Form.Item className="sm-edit-field-content" label="方案名称" required>
                    <Input
                      aria-label="方案名称"
                      value={route.name}
                      maxLength={120}
                      onChange={(event) => update({ name: event.target.value })}
                    />
                  </Form.Item>
                </FormFieldCell>
                <FormFieldCell>
                  <Form.Item
                    className="sm-edit-field-content"
                    label="优先级"
                    required
                    tooltip="数值越大优先级越高，最高优先级并列会阻止提交。"
                  >
                    <InputNumber
                      aria-label="优先级"
                      precision={0}
                      min={-2147483648}
                      max={2147483647}
                      value={route.priority}
                      onChange={(priority) => update({ priority })}
                    />
                  </Form.Item>
                </FormFieldCell>
                <FormFieldCell>
                  <Form.Item className="sm-edit-field-content" label="适用范围">
                    <Radio.Group
                      value={route.scope}
                      options={[
                        { label: '指定组织', value: 'ORG' },
                        { label: '全部组织', value: 'ALL' },
                      ]}
                      onChange={(event) =>
                        update({ scope: event.target.value, orgId: null, includeChildren: false })
                      }
                    />
                  </Form.Item>
                </FormFieldCell>
                {route.scope === 'ORG' && (
                  <>
                    <FormFieldCell>
                      <Form.Item className="sm-edit-field-content" label="适用组织" required>
                        <RefSelector
                          {...org}
                          disabled={disabled}
                          placeholder="请选择适用组织"
                          value={
                            route.orgId ? { id: route.orgId, name: orgName(route.orgId) } : null
                          }
                          onChange={(record) => {
                            if (Array.isArray(record)) return;
                            if (record)
                              setNames((previous) => ({
                                ...previous,
                                [String(record.id)]: String(record.name),
                              }));
                            update({
                              orgId: record ? String(record.id) : null,
                              includeChildren: false,
                            });
                          }}
                        />
                      </Form.Item>
                    </FormFieldCell>
                    <FormFieldCell>
                      <Form.Item className="sm-edit-field-content" label="组织范围">
                        <Checkbox
                          disabled={disabled || !route.orgId}
                          checked={route.includeChildren}
                          onChange={(event) => update({ includeChildren: event.target.checked })}
                        >
                          包含下级
                        </Checkbox>
                      </Form.Item>
                    </FormFieldCell>
                  </>
                )}
                <FormFieldCell fullWidth>
                  <Form.Item className="sm-edit-field-content" label="启动条件">
                    {condition === null ? (
                      <Alert
                        title="启动条件格式无效"
                        type="error"
                        action={
                          <Button disabled={disabled} onClick={() => update({ condition: null })}>
                            清除条件
                          </Button>
                        }
                      />
                    ) : (
                      <ConditionEditor
                        fields={head}
                        details={details}
                        value={condition}
                        disabled={disabled}
                        onChange={(next) =>
                          update({ condition: next ? JSON.stringify(next) : null })
                        }
                      />
                    )}
                  </Form.Item>
                </FormFieldCell>
              </FormFieldGrid>
            </Form>
            {route.scope === 'ALL' && (
              <Alert
                type="warning"
                title="将覆盖全部有效组织，请核对影响范围与参与人任职。"
                showIcon
              />
            )}
          </Card>
        );
      })}
    </Flex>
  );
}
