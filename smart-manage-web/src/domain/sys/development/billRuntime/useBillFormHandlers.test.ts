import { expect, it, vi } from 'vitest';
import {
  registerDomainExtensions,
  type BillFormHandler,
  type BillFormChange,
} from '@/domain/common/registry/domainExtensions';
import { createBillFormHandlers } from './useBillFormHandlers';
import type { BillDefinition, BillBinding } from './types';

function binding(key: string): BillBinding {
  return {
    id: key,
    key,
    event: 'form.change',
    enabled: true,
    bindings: { source: 'fieldA', target: 'fieldB' },
  };
}

function model(...plugins: BillBinding[]): BillDefinition {
  return {
    name: '申请',
    objectKey: 'demo.office.travel',
    entities: [
      {
        id: 'header',
        key: 'head',
        name: '单头',
        fields: [
          { id: 'fieldA', key: 'reason', type: 'TEXT', name: '事由' },
          { id: 'fieldB', key: 'summary', type: 'TEXT', name: '摘要' },
          { id: 'hidden', key: 'comment', type: 'TEXT', name: '其他' },
        ],
      },
    ],
    layout: { id: 'root', type: 'Flex', children: [] },
    listFields: [],
    operations: ['save'],
    plugins,
  };
}

function register(key: string, create: BillFormHandler['create']) {
  registerDomainExtensions([
    { views: {}, billFormHandlers: { [key]: { create, writable: ['target'] } } },
  ]);
}

function form(source: unknown) {
  return {
    getFieldValue: vi.fn((path: string[]) => (path[1] === 'reason' ? source : null)),
    setFieldValue: vi.fn(),
  };
}

const change = { values: { reason: '输入' } };

it('注册工厂按页面隔离，插件只能读取绑定的参数名和只读值，同名扩展不能覆盖', () => {
  const inspect = vi.fn();
  const create = vi.fn(() => {
    let count = 0;
    return (context: BillFormChange) => {
      inspect(context);
      return { target: String(++count) };
    };
  });
  register('test.counter', create);
  expect(() => register('test.counter', create)).toThrow('重复注册');
  expect(() => register('copyEmpty', create)).toThrow('重复注册');
  const definition = model(binding('test.counter'));
  const first = createBillFormHandlers(definition);
  const second = createBillFormHandlers(definition);
  const data = form('输入');
  first.change!({ entries: { items: [] } }, data);
  first.change!({ values: { comment: '其他' } }, data);
  expect(inspect).not.toHaveBeenCalled();
  first.change!(change, data);
  first.change!(change, data);
  second.change!(change, data);
  expect(create).toHaveBeenCalledTimes(2);
  expect(data.setFieldValue.mock.calls).toEqual(
    ['1', '2', '1'].map((value) => [['values', 'summary'], value]),
  );
  const context = inspect.mock.calls[0]![0];
  expect(context).toEqual({
    event: 'form.change',
    values: { source: '输入', target: null },
    changed: ['source'],
  });
  expect(Object.isFrozen(context.values)).toBe(true);
  expect(Object.isFrozen(context.changed)).toBe(true);
});

it('按绑定顺序读取前序插件的回填结果，失败或越权写入不留下部分变更', () => {
  const inspect = vi.fn();
  register('test.override', () => ({ values }) => {
    inspect(values.target);
    return { target: '部分结果', source: '禁止写入' };
  });
  const handlers = createBillFormHandlers(model(binding('copyEmpty'), binding('test.override')));
  const data = form('输入');
  expect(handlers.change!(change, data)).toContain('运行失败');
  expect(inspect).toHaveBeenCalledWith('输入');
  expect(data.setFieldValue).not.toHaveBeenCalled();
});

it('引用值只传递标识和显示名称，不暴露候选记录其他属性，也不与原表单共享引用', () => {
  const definition = model(binding('copyEmpty'));
  for (const field of definition.entities[0]!.fields) field.type = 'USER';
  const source = { id: '9007199254740999', name: '李明', other: '内部字段' };
  const data = form(source);
  createBillFormHandlers(definition).change!(change, data);
  expect(data.setFieldValue).toHaveBeenCalledWith(['values', 'summary'], {
    id: source.id,
    name: source.name,
  });
  expect(data.setFieldValue.mock.calls[0]![1]).not.toBe(source);
});

it('限制同实体绑定，捕获初始化异常，禁止非法类型或非绑定参数写回', () => {
  const invalid = binding('copyEmpty');
  invalid.bindings.target = 'nonHeader';
  expect(createBillFormHandlers(model(invalid)).error).toContain('字段绑定无效');
  const readOnly = model(binding('copyValue'));
  readOnly.entities[0]!.fields[1]!.rules = { readOnly: true };
  expect(createBillFormHandlers(readOnly).change!(change, form('输入'))).toContain('运行失败');
  register('test.init', () => {
    throw new Error('插件内部异常');
  });
  expect(createBillFormHandlers(model(binding('test.init'))).error).toContain('初始化失败');
  register('test.type', () => () => ({ target: false }));
  register('test.extra', () => () => ({ hidden: '不会写入' }));
  for (const key of ['test.type', 'test.extra']) {
    const data = form('输入');
    expect(createBillFormHandlers(model(binding(key))).change!(change, data)).toContain('运行失败');
    expect(data.setFieldValue).not.toHaveBeenCalled();
  }
});
