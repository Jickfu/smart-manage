import { Button, Table, Tabs, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { availableDetails, availableFields, selectedService } from './model';
import type { Business, FlowModel, FlowNode, FieldType } from './types';

interface Props {
  node: FlowNode;
  model: FlowModel;
  business?: Business;
  onClose: () => void;
}

interface InputRow {
  source: string;
  name: string;
  type: string;
  expression: string;
}

const types: Record<FieldType, string> = { NUMBER: '数值', TEXT: '文本' };
const read = (key: string) => 'variables[' + JSON.stringify(key) + ']';

function ScriptInputs({ model, business }: Pick<Props, 'model' | 'business'>) {
  // 使用当前草稿和单据声明生成读取路径，未赋值的变量也应能查到。
  const rows: InputRow[] = [
    { source: '系统', name: '全部只读输入', type: '对象', expression: 'variables' },
    ...Object.entries(business?.conditionFields ?? {}).map(([key, type]) => ({
      source: '单据字段',
      name: business?.conditionLabels?.[key] || key,
      type: types[type],
      expression: read(key),
    })),
  ];
  for (const detail of availableDetails(business)) {
    const path = read(detail.value);
    rows.push({ source: '单据明细', name: detail.label, type: '数组', expression: path });
    for (const field of detail.fields) {
      rows.push({
        source: detail.label,
        name: field.label,
        type: types[field.type],
        expression: path + '[0]?.[' + JSON.stringify(field.value) + ']',
      });
    }
  }
  for (const variable of model.variables ?? []) {
    if (variable.key) {
      rows.push({
        source: '流程变量',
        name: variable.name || variable.key,
        type: types[variable.type],
        expression: read(variable.key),
      });
    }
  }
  return (
    <div className="sm-wf-script-section">
      <p>
        脚本通过 <code>variables</code> 读取当前节点的输入。申请人、组织、单据编号和实例 ID
        不会自动注入。
      </p>
      {!business && (
        <p className="sm-wf-hint">选择业务单据后，这里会列出该单据开放的字段和明细。</p>
      )}
      <Table<InputRow>
        size="small"
        pagination={false}
        dataSource={rows}
        rowKey="expression"
        columns={[
          { title: '来源', dataIndex: 'source', width: 116, ellipsis: true },
          { title: '名称', dataIndex: 'name', width: 150, ellipsis: true },
          { title: '类型', dataIndex: 'type', width: 68, ellipsis: true },
          {
            title: '读取方式',
            dataIndex: 'expression',
            ellipsis: true,
            render: (expression: string) => (
              <Typography.Text
                className="sm-wf-script-read"
                copyable={{ text: expression, tooltips: ['复制读取方式', '已复制'] }}
              >
                <code className="sm-wf-script-expression" title={expression}>
                  {expression}
                </code>
              </Typography.Text>
            ),
          },
        ]}
      />
      <p>
        流程变量可取自单据字段、默认值或前序节点的输出。尚未赋值时可用 <code>??</code>{' '}
        指定缺省值。明细从第 0 行开始，空集合为 <code>[]</code>。
      </p>
      <p>
        要保存计算结果，请在“处理结果”中选择输出变量，再用 <code>return</code>{' '}
        返回值。脚本不能直接修改输入对象或明细行。
      </p>
    </div>
  );
}

function Example({
  title,
  code,
  description,
}: {
  title: string;
  code: string;
  description: string;
}) {
  const feedback = useOperationFeedback();
  async function copy() {
    try {
      await navigator.clipboard.writeText(code);
      feedback.success('示例已复制');
    } catch {
      feedback.warning('无法写入剪贴板，请选中示例手动复制');
    }
  }
  return (
    <section>
      <div className="sm-wf-section">
        <h4>{title}</h4>
        <Button type="link" onClick={copy}>
          复制示例
        </Button>
      </div>
      <p>{description}</p>
      <pre>{code}</pre>
    </section>
  );
}

function ServiceGuide({ node, business }: Pick<Props, 'node' | 'business'>) {
  const services = business?.services ?? [];
  const selected = selectedService(business, node.service);
  return (
    <div className="sm-wf-script-section">
      <h4>当前单据可用的业务服务</h4>
      {!business ? (
        <p>请先在“流程信息”中选择业务单据。</p>
      ) : services.length ? (
        services.map((service) => (
          <p key={service.key}>
            {service.name} · <code>{service.code}</code> · {service.ownerName} ·{' '}
            {service.privateToDocument ? '单据私有' : '公开'} ·{' '}
            {selected?.key === service.key ? '当前节点已选择' : '当前节点未选择'}
          </p>
        ))
      ) : (
        <p>{business.name}未开放业务服务。仅返回 true 不会调用业务服务。</p>
      )}
      <h4>如何调用业务服务</h4>
      <ol>
        <li>
          在“节点信息 → 处理结果 →
          业务服务”中选择公开服务或本单据的私有服务。写入单据的服务须放在审批通过之后。
        </li>
        <li>
          在“输入参数”中填写固定值或选择同类型的流程变量。在“输出参数”中选择接收服务返回值的变量，供后续节点使用。
        </li>
        <li>
          在“脚本内容”中返回布尔值 <code>true</code>。返回 <code>false</code> 或字符串{' '}
          <code>"true"</code>{' '}
          会阻止流程继续执行。脚本输出可留空，如需保留该布尔值，须另选不参与当前服务参数绑定的文本变量。
        </li>
      </ol>
      <Example
        title="调用已授权服务"
        description="例如，选择计算日期间隔的服务后，绑定开始、结束日期和接收相差天数的数值变量。"
        code="return true;"
      />
      <h4>引擎如何传参</h4>
      <p>
        脚本返回布尔值 <code>true</code> 后，引擎按当前节点的配置取值并调用业务方的{' '}
        <code>WorkflowBusiness.executeService</code>
        。单据、组织、流程实例和触发人由引擎核实，脚本不能替换这些身份信息。
      </p>
      <p>
        工作流脚本不提供运维控制台的 <code>app.getService()</code>
        。脚本试算只验证返回值，不调用业务服务或生成单据。
      </p>
    </div>
  );
}

function ScriptSamples({ model, business }: Pick<Props, 'model' | 'business'>) {
  const amount = availableFields(business, model).find((field) => field.type === 'NUMBER');
  const details = availableDetails(business);
  return (
    <div className="sm-wf-script-section">
      <p>
        以下 JavaScript
        示例用于未选择业务服务的脚本节点。每次使用一个示例，返回值可为文本、有限数值、布尔值或人员
        ID 字符串数组。
      </p>
      {amount && (
        <Example
          title="按数值判断"
          description={'按「' + amount.label + '」判断是否需要复核，结果可写入文本变量。'}
          code={
            'const amount = ' +
            read(amount.value) +
            ';\nif (amount == null) return "未填写";\nreturn amount > 3 ? "需要复核" : "无需复核";'
          }
        />
      )}
      {details.map((detail) => (
        <Example
          key={detail.value}
          title={'统计' + detail.label + '行数'}
          description="返回数值，明细为空时返回 0。"
          code={'return ' + read(detail.value) + '.length;'}
        />
      ))}
      <Example
        title="指定多人审批"
        description="将示例 ID 换成实际用户 ID，保留引号，最多 500 人。结果以英文逗号分隔，写入无单据来源且无人工节点或业务服务写入的文本变量，再在审批节点选择该人员变量。"
        code="return ['101', '102'];"
      />
    </div>
  );
}

export function ScriptReference({ node, model, business, onClose }: Props) {
  return (
    <AppModal
      title="脚本参考"
      width={860}
      open
      bodyMode="fixed"
      onCancel={onClose}
      footer={
        <Button type="primary" onClick={onClose}>
          关闭
        </Button>
      }
    >
      <div className="sm-wf-dialog sm-wf-script-guide">
        <Tabs
          className="sm-wf-script-tabs"
          classNames={{ body: 'sm-wf-script-body', content: 'sm-wf-script-scroll' }}
          items={[
            {
              key: 'variables',
              label: '系统变量',
              children: <ScriptInputs model={model} business={business} />,
            },
            {
              key: 'service',
              label: '业务服务',
              children: <ServiceGuide node={node} business={business} />,
            },
            {
              key: 'samples',
              label: '脚本示例',
              children: <ScriptSamples model={model} business={business} />,
            },
          ]}
        />
      </div>
    </AppModal>
  );
}
