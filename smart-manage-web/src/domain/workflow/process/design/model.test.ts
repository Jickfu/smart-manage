import { describe, expect, it } from 'vitest';
import {
  checkDraft,
  conditionError,
  createEdge,
  createNode,
  hasAutomation,
  newDraft,
  noticeVariables,
  outputVariables,
  parseCondition,
  parseModel,
  participantVariables,
  previewCondition,
  removeCell,
  versionChanges,
} from './model';
import type { Business, Condition } from './types';
import { leave } from './__fixtures__/business';

const business: Business = {
  ...leave,
  conditionFields: { days: 'NUMBER', reason: 'TEXT' },
};

function approved() {
  const draft = newDraft();
  draft.code = 'demo';
  draft.businessType = business.key;
  draft.name = business.name;
  draft.model.nodes[1]!.leaders = true;
  return draft;
}

describe('流程编辑模型', () => {
  it('保存与载入按格式版本工作，未标记的首版模型补全版本后不产生设计差异', () => {
    const { model } = approved();
    expect(model.schemaVersion).toBe(1);
    const original = JSON.stringify({ ...model, schemaVersion: undefined });
    const loaded = parseModel(original)!;
    expect(loaded).toEqual(model);
    expect(versionChanges(loaded, model)).toEqual([]);
    expect(parseModel(JSON.stringify(loaded))?.schemaVersion).toBe(1);
    for (const schemaVersion of [null, false, true, 0, 1.5, 2, '1', {}, []]) {
      expect(parseModel(JSON.stringify({ ...model, schemaVersion }))).toBeNull();
    }
  });
  it('根条件和明细过滤允许单个判断，回读后仍可在条件编辑器中维护', () => {
    const simple = { field: 'days', operator: 'GT', value: '3' };
    const condition = parseCondition(JSON.stringify(simple));
    expect(condition).toEqual({ logic: 'AND', rules: [simple] });
    expect(previewCondition(condition)).toBe('days 大于 3');
    const zero = parseCondition(JSON.stringify({ ...simple, value: 0 }));
    expect(previewCondition(zero)).toBe('days 大于 0');
    expect(conditionError(zero)).toBeUndefined();
    const { model } = approved();
    const detail = { collection: 'entries', aggregate: 'ANY', filter: simple };
    const copy = parseModel(
      JSON.stringify({ ...model, edges: [{ ...model.edges[0], condition: detail }] }),
    );
    expect(copy?.edges[0]?.condition).toEqual({
      logic: 'AND',
      rules: [{ ...detail, filter: condition }],
    });
  });
  it('节点与连线共用画布标识，必须唯一，折点必须能定位', () => {
    const { model } = approved();
    const edge = model.edges[0]!;
    const parse = (change: object) =>
      parseModel(
        JSON.stringify({
          ...model,
          edges: [{ ...edge, ...change }, model.edges[1]],
        }),
      );
    expect(parse({ id: model.nodes[0]!.id })).toBeNull();
    expect(parse({ id: model.edges[1]!.id })).toBeNull();
    expect(parse({ vertices: [{ x: 30 }] })).toBeNull();
    const imported = parse({ priority: undefined })!;
    expect(createEdge(imported, edge.source, edge.target).priority).toBe(1);
  });
  it('三种入口节点可回读，标签、折点和条件不互相覆盖', () => {
    const draft = approved();
    const line = draft.model.edges[1]!;
    line.label = '其他';
    line.vertices = [{ x: 40, y: 50 }];
    line.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '3' }] };
    const copy = parseModel(JSON.stringify(draft.model))!;
    expect(copy).toEqual(draft.model);
    expect(copy.edges[1]?.isDefault).toBe(false);
    expect(checkDraft(draft)).toBeUndefined();
  });
  it('条件线必须有独立优先级，默认线独立于名称', () => {
    const draft = approved();
    const first = draft.model.edges[1]!;
    const second = createEdge(draft.model, first.source, first.target);
    draft.model.edges.push(second);
    expect(checkDraft(draft)?.id).toBe(first.id);
    first.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '3' }] };
    second.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'LE', value: '3' }] };
    second.priority = first.priority;
    expect(checkDraft(draft)?.message).toContain('优先级');
    second.condition = undefined;
    second.isDefault = true;
    expect(checkDraft(draft)).toBeUndefined();
    first.isDefault = true;
    expect(checkDraft(draft)?.message).toContain('缺省');
  });
  it('任意成功路径都需要审批，合流不能掩盖绕过审批的路线', () => {
    const draft = approved();
    const first = draft.model.edges[0]!;
    first.isDefault = true;
    const bypass = createEdge(draft.model, first.source, draft.model.nodes[2]!.id);
    bypass.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'EQ', value: '1' }] };
    draft.model.edges.push(bypass);
    expect(checkDraft(draft)?.message).toContain('审批');
  });
  it('会审是单个审批节点，比例不因人数增加变为小数门槛', () => {
    const draft = approved();
    const node = draft.model.nodes[1]!;
    const joint = createNode('joint', node);
    expect(joint.type).toBe('approval');
    expect(joint.mode).toBe('ALL');
    Object.assign(node, {
      leaders: false,
      userIds: ['1', '2', '3'],
      mode: 'RATIO',
      numerator: 2,
      denominator: 3,
    });
    expect(checkDraft(draft)).toBeUndefined();
    node.numerator = 4;
    expect(checkDraft(draft)?.id).toBe(node.id);
  });
  it('删除节点清理相关连线，原始模型仍可用于撤销', () => {
    const { model } = approved();
    const result = removeCell(model, model.nodes[1]!.id);
    expect(result.edges).toEqual([]);
    expect(model.edges).toHaveLength(2);
    expect(result.nodes).toHaveLength(2);
  });
  it('精确预览分组、空值与变量比较', () => {
    const input: Condition = {
      logic: 'AND',
      rules: [
        { field: 'days', operator: 'GT', valueField: 'limit' },
        {
          logic: 'OR',
          rules: [
            { field: 'memo', operator: 'EMPTY' },
            { field: 'memo', operator: 'EQ', value: '外出' },
          ],
        },
      ],
    };
    expect(previewCondition(input)).toBe('days 大于 limit 且 (memo 为空 或 memo 等于 “外出”)');
    expect(conditionError(input)).toBeUndefined();
    input.rules.push({ logic: 'OR', rules: [] });
    expect(conditionError(input)).toBeDefined();
  });
  it('出差动作必填，未配置不会提示校验通过', () => {
    const draft = approved();
    const travel = { ...business, requiredAction: 'createExpense' };
    expect(checkDraft(draft, travel)?.message).toContain('业务动作');
    const action = createNode('action', { x: 250, y: 90 });
    action.action = 'createExpense';
    const line = draft.model.edges[1]!;
    draft.model.nodes.push(action);
    draft.model.edges.push(createEdge(draft.model, action.id, line.target));
    line.target = action.id;
    expect(checkDraft(draft, travel)).toBeUndefined();
    draft.model.edges.at(-1)!.condition = {
      logic: 'AND',
      rules: [{ field: 'days', operator: 'LT', value: '2' }],
    };
    expect(checkDraft(draft, travel)?.message).toContain('无条件');
    draft.model.edges.at(-1)!.condition = undefined;
    draft.model.edges[0]!.target = action.id;
    draft.model.edges.at(-1)!.target = draft.model.nodes[1]!.id;
    line.target = draft.model.nodes[2]!.id;
    expect(checkDraft(draft, travel)?.message).toContain('审批通过后');
  });
  it('请求业务动作必须返回 true，仅可将结果输出到文本变量', () => {
    const draft = approved();
    const { model } = draft;
    const provider = { ...business, requiredAction: 'createExpense' };
    const script = createNode('script', { x: 200, y: 90 });
    script.script = 'return true;';
    model.variables = [
      { key: 'amount', name: '金额', type: 'NUMBER' },
      { key: 'receipt', name: '回执', type: 'TEXT' },
    ];
    model.nodes.push(script);
    const line = model.edges[1]!;
    model.edges.push(createEdge(model, script.id, line.target));
    line.target = script.id;
    expect(outputVariables(model, script)).toHaveLength(2);
    script.action = provider.requiredAction;
    expect(outputVariables(model, script).map((item) => item.key)).toEqual(['receipt']);
    expect(checkDraft(draft, provider)).toBeUndefined();
    script.output = 'receipt';
    expect(checkDraft(draft, provider)).toBeUndefined();
    script.output = 'amount';
    expect(checkDraft(draft, provider)).toMatchObject({
      id: script.id,
      message: expect.stringContaining('文本变量'),
    });
  });
  it('流程变量从同类型单据字段取值，输出和人员引用的变量重命名后可定位错误', () => {
    const draft = approved();
    const variable = {
      key: 'days',
      name: '审批天数',
      type: 'NUMBER' as const,
      source: 'days',
      defaultValue: '3',
    };
    draft.model.variables = [variable];
    expect(checkDraft(draft, business)?.message).toContain('重复');
    variable.key = 'approvalDays';
    expect(checkDraft(draft, business)).toBeUndefined();
    variable.source = 'reason';
    expect(checkDraft(draft, business)?.message).toContain('类型');
    variable.source = 'days';
    variable.defaultValue = '一';
    expect(checkDraft(draft, business)?.message).toContain('默认值');
    variable.defaultValue = '3';
    const approval = draft.model.nodes[1]!;
    approval.participantVariable = 'invalid';
    expect(checkDraft(draft, business)?.id).toBe(approval.id);
    approval.participantVariable = undefined;
    const script = createNode('script', { x: 200, y: 90 });
    draft.model.nodes.push(script);
    expect(checkDraft(draft, business)?.message).toContain('脚本');
    script.script = 'return 1;';
    script.output = 'days';
    expect(checkDraft(draft, business)?.message).toContain('输出变量');
  });
  it('按字段类型校验条件的比较方式、变量引用和十进制常量', () => {
    const draft = approved();
    const line = draft.model.edges[1]!;
    line.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '1e3' }] };
    expect(checkDraft(draft, business)?.message).toContain('十进制');
    line.condition.rules = [{ field: 'days', operator: 'GT', valueField: 'reason' }];
    expect(checkDraft(draft, business)?.message).toContain('同类型');
    line.condition.rules = [{ field: 'reason', operator: 'GT', value: '测试' }];
    expect(checkDraft(draft, business)?.message).toContain('文本');
    line.condition.rules = [{ field: 'invalid', operator: 'EMPTY' }];
    expect(checkDraft(draft, business)?.id).toBe(line.id);
    line.condition.rules = [{ field: 'days', operator: 'GT', value: '2.50' }];
    expect(checkDraft(draft, business)).toBeUndefined();
  });
  it('不把端点缺失的存量数据交给画布', () => {
    const draft = approved();
    draft.model.edges[0]!.target = 'missing';
    expect(parseModel(JSON.stringify(draft.model))).toBeNull();
  });
  it.each(['approval', 'manual', 'message'] as const)(
    '%s 选择的人员变量不能来自单据输入或人工节点输出',
    (type) => {
      const draft = approved();
      const { model } = draft;
      const node = model.nodes[1]!;
      Object.assign(node, { type, message: '申请已提交', participantVariable: 'reviewers' });
      model.variables = [
        { key: 'reviewers', name: '审批人员', type: 'TEXT', defaultValue: '201,202' },
        { key: 'document', name: '单据传入', type: 'TEXT', source: 'reason' },
        { key: 'number', name: '数值', type: 'NUMBER' },
        { key: 'opinion', name: '意见', type: 'TEXT' },
      ];
      const manual = createNode('manual', { x: 220, y: 300 });
      const script = createNode('script', { x: 400, y: 300 });
      script.output = 'reviewers';
      manual.output = 'opinion';
      model.nodes.push(manual, script);
      expect(participantVariables(model).map((item) => item.key)).toEqual(['reviewers']);
      expect(outputVariables(model, manual).some((item) => item.key === 'reviewers')).toBe(false);
      expect(outputVariables(model, script).some((item) => item.key === 'reviewers')).toBe(true);
      for (const invalid of ['reason', 'document', 'opinion', 'number']) {
        node.participantVariable = invalid;
        expect(checkDraft(draft, business)).toMatchObject({
          id: node.id,
          message: expect.stringContaining('人员变量'),
        });
      }
      node.participantVariable = 'reviewers';
      manual.output = 'reviewers';
      expect(checkDraft(draft, business)?.id).toBe(node.id);
    },
  );
  it('按标识对比版本并隐藏脚本和变量原值', () => {
    const { model } = approved();
    const script = createNode('script', { x: 0, y: 0 });
    script.script = 'return 100;';
    model.nodes.push(script);
    model.variables = [{ key: 'amount', name: '金额', type: 'NUMBER', defaultValue: '1' }];
    const copy = structuredClone(model);
    copy.nodes.reverse();
    expect(versionChanges(model, copy)).toEqual([]);
    copy.nodes[0]!.script = 'return 200;';
    copy.variables![0]!.defaultValue = '2';
    copy.edges.pop();
    expect(versionChanges(model, copy)).toEqual([
      '修改节点「脚本」的脚本',
      '修改变量「金额」的默认值',
      '删除连线「审批 → 结束」',
    ]);
  });
  it('消息模板按通知权限筛选流程变量，拒绝人员、单据、明细和表达式，纯文本保持原样', () => {
    const draft = approved();
    const { model } = draft;
    model.variables = [
      { key: 'count', name: '天数', type: 'NUMBER', source: 'days', allowNotice: true },
      { key: 'privateValue', name: '内部说明', type: 'TEXT' },
      { key: 'person', name: '审批人', type: 'TEXT', allowNotice: true },
    ];
    const node = model.nodes[1]!;
    node.participantVariable = 'person';
    node.enterMessage = '请假 ${count} 天';
    node.leaveMessage = '${days}';
    const original = structuredClone(model);
    expect(hasAutomation(model)).toBe(false);
    expect(checkDraft(draft, business)).toBeUndefined();
    expect(noticeVariables(model).map((variable) => variable.key)).toEqual(['count']);
    node.enterMessageTemplate = true;
    expect(hasAutomation(model)).toBe(true);
    expect(checkDraft(draft, business)).toBeUndefined();
    expect(versionChanges(original, model)).toEqual(['修改节点「审批」的进入通知']);
    node.leaveMessageTemplate = true;
    for (const content of [
      '${days}',
      '${privateValue}',
      '${person}',
      '${entries[0]}',
      '${count+1}',
      '${count',
      '${}',
      '${${count}}',
    ]) {
      node.leaveMessage = content;
      expect(checkDraft(draft, business)?.id).toBe(node.id);
    }
    node.leaveMessage = '${count}${count}';
    expect(checkDraft(draft, business)).toBeUndefined();
    model.variables[0]!.allowNotice = false;
    expect(checkDraft(draft, business)?.id).toBe(node.id);
    expect(versionChanges(original, model)).toContain('修改变量「天数」的可用于通知');
  });
});
