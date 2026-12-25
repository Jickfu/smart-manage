import { useRef, useState } from 'react';
import type { Key } from 'react';
import { Form, Input, InputNumber } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { FormListFieldData, FormListOperation } from 'antd/es/form';
import { BeijingDatePicker as DatePicker } from '@/domain/common/component/BeijingDatePicker';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import {
  getDatePickerValueProps,
  normalizeDatePickerValue,
} from '@/domain/common/page/edit/dateFormValue';
import './travel.css';

function fields(expense: boolean, adding: boolean, snapshot: boolean): EditField[] {
  const locationRules = [{ required: true, whitespace: true, max: 100 }];
  const source: EditField[] = [
    {
      label: '单据编号',
      dataIndex: 'number',
      type: 'text',
      disabled: true,
      placeholder: '保存时生成',
    },
    ...(expense
      ? [{ label: '来源出差单号', dataIndex: 'sourceNumber', type: 'readonly' as const }]
      : []),
    { label: '业务日期', dataIndex: 'bizDate', type: 'date', rules: [{ required: true }] },
    { label: '所属组织', dataIndex: 'orgName', type: 'readonly' },
    { label: '出差人', dataIndex: 'applicantName', type: 'readonly' },
    { label: '出发地', dataIndex: 'departure', type: 'text', rules: locationRules },
    { label: '目的地', dataIndex: 'destination', type: 'text', rules: locationRules },
    { label: '出差开始', dataIndex: 'startDate', type: 'date', rules: [{ required: true }] },
    {
      label: '出差结束',
      dataIndex: 'endDate',
      type: 'date',
      rules: [
        { required: true },
        ({ getFieldValue }) => ({
          validator: async (_rule, value: string | undefined) => {
            if (value && getFieldValue('startDate') && value < getFieldValue('startDate'))
              throw new Error('出差结束日期不得早于开始日期');
          },
        }),
      ],
    },
  ];
  if (!adding) {
    source.push({
      label: snapshot ? '提交时状态' : '单据状态',
      dataIndex: 'billStatusName',
      type: 'readonly',
    });
    source.push({
      label: expense || snapshot ? '预计费用（元）' : '已保存预计额（元）',
      dataIndex: 'estimatedAmount',
      type: 'readonly',
    });
    if (expense)
      source.push({ label: '已存实际额（元）', dataIndex: 'actualAmount', type: 'readonly' });
  }
  source.push({
    label: '出差事由',
    dataIndex: 'reason',
    type: 'textarea',
    fullWidth: true,
    rows: 2,
    rules: [{ required: true, whitespace: true, max: 1000 }],
  });
  return source;
}

export function useTravelSections(
  expense: boolean,
  adding: boolean,
  mode: 'document' | 'snapshot' = 'document',
) {
  const snapshot = mode === 'snapshot';
  const [selected, setSelected] = useState<Key[]>([]);
  const operations = useRef<FormListOperation | null>(null);
  const indexes = useRef(new Map<Key, number>());
  const renderEntries = (editable: boolean) => (
    <Form.List
      name="entries"
      rules={
        expense
          ? []
          : [
              {
                validator: async (_rule, rows: unknown[]) => {
                  if (!rows?.length) throw new Error('至少需要一行预计费用');
                },
              },
            ]
      }
    >
      {(lines, { add, remove, move }) => {
        operations.current = { add, remove, move };
        indexes.current = new Map(lines.map((line) => [line.key, line.name]));
        // 保存时会临时取消勾选列，固定业务列键，避免把相邻字段的内容交给金额规则校验。
        const columns: ColumnsType<FormListFieldData> = [
          {
            title: <RequiredDetailColumnTitle>费用日期</RequiredDetailColumnTitle>,
            key: 'costDate',
            width: 170,
            render: (_value, line) => (
              <Form.Item
                name={[line.name, 'costDate']}
                getValueProps={getDatePickerValueProps}
                normalize={normalizeDatePickerValue}
                rules={[{ required: true, message: '请选择费用日期' }]}
              >
                <DatePicker className="sm-travel-date" variant="borderless" disabled={!editable} />
              </Form.Item>
            ),
          },
          {
            title: <RequiredDetailColumnTitle>费用项目</RequiredDetailColumnTitle>,
            key: 'item',
            width: 280,
            render: (_value, line) => (
              <Form.Item
                name={[line.name, 'item']}
                rules={[
                  {
                    required: true,
                    whitespace: true,
                    max: 100,
                    message: '请输入不超过 100 字的费用项目',
                  },
                ]}
              >
                <Input variant="borderless" disabled={!editable} />
              </Form.Item>
            ),
          },
          {
            title: <RequiredDetailColumnTitle>金额（元）</RequiredDetailColumnTitle>,
            key: 'amount',
            width: 220,
            render: (_value, line) => (
              <Form.Item
                name={[line.name, 'amount']}
                rules={[
                  { required: true, message: '请输入金额' },
                  {
                    pattern: /^(?!0+(?:\.0+)?$)(?:0|[1-9]\d{0,13})(?:\.\d{1,2})?$/,
                    message: '请输入大于零的金额，最多两位小数',
                  },
                ]}
              >
                <InputNumber variant="borderless" stringMode disabled={!editable} />
              </Form.Item>
            ),
          },
        ];
        return (
          <EditableDetailTable
            editable={editable}
            rowKey={(line) => line.key}
            columns={columns}
            dataSource={lines}
            selectedRowKeys={selected}
            onSelectedRowKeysChange={setSelected}
          />
        );
      }}
    </Form.List>
  );
  return [
    {
      key: 'basic',
      label: snapshot ? '本轮提交的单据详情' : expense ? '来源行程' : '基本信息',
      content: (editable: boolean) => (
        <EditFormFields
          fields={fields(expense, adding, snapshot)}
          editable={!expense && editable}
        />
      ),
    },
    {
      key: 'entries',
      label: expense ? '实际费用' : '预计费用',
      content: renderEntries,
      extra: (editable: boolean) =>
        editable ? (
          <div className="sm-travel-commands">
            <EditSectionActionButton onClick={() => operations.current?.add({})}>
              新增
            </EditSectionActionButton>
            <EditSectionActionButton
              danger
              disabled={!selected.length}
              onClick={() => {
                const positions = selected
                  .map((key) => indexes.current.get(key))
                  .filter((index): index is number => index !== undefined);
                operations.current?.remove(positions);
                setSelected([]);
              }}
            >
              删除
            </EditSectionActionButton>
          </div>
        ) : undefined,
    },
  ];
}
