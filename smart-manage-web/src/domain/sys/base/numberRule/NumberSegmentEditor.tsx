import { useState, type Key, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { Form, Input, InputNumber, Select } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { FormListOperation, FormListFieldData } from 'antd/es/form';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { formatBudget, formatError, maxSegments } from './numberFormat';
import type { NumberReference, NumberRuleSegment, NumberSegmentType } from './types';
import './NumberRuleEditPage.css';

const segmentTypeOptions = [
  { label: '固定值', value: 'FIXED' },
  { label: '业务变量', value: 'VARIABLE' },
  { label: '日期', value: 'DATE' },
  { label: '顺序号', value: 'SEQUENCE' },
];

interface PreviewProps {
  preview?: string;
  problem?: string;
  children?: ReactNode;
}

/** 设计器提供即时示例，运维页按权限调用真实预览。两处共用格式容量和错误提示。 */
export function NumberFormatPreview({ preview, problem, children }: PreviewProps) {
  const form = Form.useFormInstance();
  const segments = Form.useWatch('segments', form) as NumberRuleSegment[] | undefined;
  const startValue = Form.useWatch('startValue', form) as number;
  const { variableCount, used, available } = formatBudget(segments ?? [], startValue);
  const budget = variableCount
    ? `首号变量共可用 ${available} 个字符${variableCount > 1 ? '（共 ' + variableCount + ' 段）' : ''}`
    : `首号长度 ${used} / 64`;
  return (
    <div className="sm-number-rule-preview">
      <div className="sm-number-rule-preview-content">
        <span className="sm-number-rule-preview-label">格式预览</span>
        <code title={preview} className={preview ? '' : 'sm-number-rule-preview-placeholder'}>
          {preview || '示例编号'}
        </code>
        <span
          className={problem ? 'sm-number-rule-preview-problem' : 'sm-number-rule-preview-hint'}
        >
          {problem || budget + ' · 预览不占用流水'}
        </span>
      </div>
      {children}
    </div>
  );
}

interface SegmentEditorProps {
  editable: boolean;
  preview: ReactNode;
  actionsHost: HTMLDivElement | null;
}

export const NumberSegmentEditor = ({ editable, actionsHost, preview }: SegmentEditorProps) => {
  const [selectedRowKeys, setSelectedRowKeys] = useState<Key[]>([]);
  const form = Form.useFormInstance();
  const reference = Form.useWatch('reference', { form, preserve: true }) as
    | Pick<NumberReference, 'variables'>
    | undefined;
  const variableOptions = (type: 'VARIABLE' | 'DATE') =>
    reference?.variables
      .filter((variable) => variable.segmentType === type)
      .map((variable) => ({ label: variable.name, value: variable.key })) ?? [];

  return (
    <Form.List
      name="segments"
      rules={[
        {
          validator: async (_, value: NumberRuleSegment[]) => {
            const problem = formatError(
              value,
              form.getFieldValue('reference'),
              form.getFieldValue('resetPeriod'),
              form.getFieldValue('startValue'),
            );
            if (problem) throw new Error(problem);
          },
        },
      ]}
    >
      {(fields, operations) => {
        const columns: ColumnsType<(typeof fields)[number]> = [
          { title: '顺序', width: 54, render: (_, __, index) => index + 1 },
          {
            title: <RequiredDetailColumnTitle>值类型</RequiredDetailColumnTitle>,
            width: 130,
            render: (_, field) => (
              <Form.Item
                name={[field.name, 'segmentType']}
                rules={[{ required: true, message: '请选择值类型' }]}
              >
                <Select
                  variant="borderless"
                  disabled={!editable}
                  options={segmentTypeOptions}
                  onChange={() => {
                    // 类型变化时隐藏输入的旧值不能重新混入新类型。
                    for (const key of ['value', 'format', 'length'])
                      form.setFieldValue(['segments', field.name, key], undefined);
                  }}
                />
              </Form.Item>
            ),
          },
          {
            title: '值/来源',
            render: (_, field) => (
              <Form.Item noStyle shouldUpdate>
                {() => {
                  const type = form.getFieldValue(['segments', field.name, 'segmentType']) as
                    | NumberSegmentType
                    | undefined;
                  if (type === 'VARIABLE' || type === 'DATE') {
                    return (
                      <Form.Item
                        name={[field.name, 'value']}
                        rules={[{ required: true, message: '请选择值或来源' }]}
                      >
                        <Select
                          variant="borderless"
                          disabled={!editable}
                          placeholder="选择受控业务变量"
                          options={variableOptions(type)}
                        />
                      </Form.Item>
                    );
                  }
                  if (type === 'FIXED') {
                    return (
                      <Form.Item
                        name={[field.name, 'value']}
                        rules={[{ required: true, whitespace: true, message: '请输入固定值' }]}
                      >
                        <Input
                          variant="borderless"
                          disabled={!editable}
                          maxLength={200}
                          placeholder="固定文本"
                        />
                      </Form.Item>
                    );
                  }
                  return <Input variant="borderless" disabled placeholder="由流水计数器生成" />;
                }}
              </Form.Item>
            ),
          },
          {
            title: '格式/长度',
            width: 150,
            render: (_, field) => (
              <Form.Item noStyle shouldUpdate>
                {() => {
                  const type = form.getFieldValue(['segments', field.name, 'segmentType']) as
                    | NumberSegmentType
                    | undefined;
                  if (type === 'DATE') {
                    return (
                      <Form.Item
                        name={[field.name, 'format']}
                        rules={[{ required: true, message: '请选择日期格式' }]}
                      >
                        <Select
                          variant="borderless"
                          disabled={!editable}
                          options={[
                            { label: 'yyyy', value: 'yyyy' },
                            { label: 'yyyyMM', value: 'yyyyMM' },
                            { label: 'yyyyMMdd', value: 'yyyyMMdd' },
                          ]}
                        />
                      </Form.Item>
                    );
                  }
                  if (type === 'SEQUENCE') {
                    return (
                      <Form.Item
                        name={[field.name, 'length']}
                        rules={[{ required: true, message: '请输入流水号位数' }]}
                      >
                        <InputNumber
                          variant="borderless"
                          disabled={!editable}
                          min={1}
                          max={18}
                          precision={0}
                        />
                      </Form.Item>
                    );
                  }
                  return <Input variant="borderless" disabled />;
                }}
              </Form.Item>
            ),
          },
          {
            title: '段后分隔符',
            width: 130,
            render: (_, field) => (
              <Form.Item name={[field.name, 'separator']}>
                <Input
                  variant="borderless"
                  disabled={!editable}
                  maxLength={10}
                  placeholder="可留空"
                />
              </Form.Item>
            ),
          },
        ];
        return (
          <div className="sm-number-rule-segments">
            {/* 标题栏操作沿用同一次 Form.List 渲染的行键和顺序，插入、删除或移动后重新定位。 */}
            {editable &&
              actionsHost &&
              createPortal(
                <SegmentActions
                  fields={fields}
                  operations={operations}
                  selectedRowKeys={selectedRowKeys}
                  clearSelection={() => setSelectedRowKeys([])}
                />,
                actionsHost,
              )}
            <EditableDetailTable
              editable={editable}
              showIndexColumn={false}
              rowKey="key"
              columns={columns}
              dataSource={fields}
              tableLayout="fixed"
              scroll={{ x: 800 }}
              selectedRowKeys={selectedRowKeys}
              onSelectedRowKeysChange={setSelectedRowKeys}
            />
            {preview}
          </div>
        );
      }}
    </Form.List>
  );
};

interface SegmentActionsProps {
  selectedRowKeys: Key[];
  clearSelection: () => void;
  fields: FormListFieldData[];
  operations: FormListOperation;
}

const SegmentActions = ({
  fields,
  operations,
  selectedRowKeys,
  clearSelection,
}: SegmentActionsProps) => {
  const form = Form.useFormInstance();
  const selectedIndexes = fields
    .filter((field) => selectedRowKeys.includes(field.key))
    .map((field) => field.name);
  const selectedIndex = selectedIndexes.length === 1 ? selectedIndexes[0] : undefined;
  return (
    <div className="sm-number-rule-segment-actions">
      <EditSectionActionButton
        disabled={fields.length >= maxSegments}
        onClick={() => {
          const segments = (form.getFieldValue('segments') ?? []) as NumberRuleSegment[];
          const sequenceIndex = segments.findIndex((segment) => segment.segmentType === 'SEQUENCE');
          operations.add(
            { segmentType: 'FIXED', value: '', separator: segments.length ? '-' : '' },
            sequenceIndex < 0 ? segments.length : sequenceIndex,
          );
        }}
      >
        添加格式段
      </EditSectionActionButton>
      <EditSectionActionButton
        disabled={selectedIndex === undefined || selectedIndex === 0}
        onClick={() => {
          if (selectedIndex !== undefined) operations.move(selectedIndex, selectedIndex - 1);
        }}
      >
        上移
      </EditSectionActionButton>
      <EditSectionActionButton
        disabled={selectedIndex === undefined || selectedIndex === fields.length - 1}
        onClick={() => {
          if (selectedIndex !== undefined) operations.move(selectedIndex, selectedIndex + 1);
        }}
      >
        下移
      </EditSectionActionButton>
      <EditSectionActionButton
        danger
        disabled={!selectedIndexes.length}
        onClick={() => {
          operations.remove(selectedIndexes);
          clearSelection();
        }}
      >
        删除
      </EditSectionActionButton>
    </div>
  );
};
