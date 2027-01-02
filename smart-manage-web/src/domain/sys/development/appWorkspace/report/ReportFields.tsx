import type { ReactNode } from 'react';
import { Alert, Button, Card, Flex, Form, Input, Select, Typography } from 'antd';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { billStatusOptions } from '../../billRuntime/listModel';
import ReportChart from '../../report/ReportChart';
import type { ReportDefinition, ReportSource, ReportStatus } from '../../report/types';
import { bindSource, bindValue, dependencyIssue, numericFields } from './designModel';
import LineFields from './LineFields';

function Field({
  label,
  required,
  children,
}: {
  label: string;
  required?: boolean;
  children: ReactNode;
}) {
  return (
    <FormFieldCell>
      <Form.Item label={label} required={required} className="sm-edit-field-content">
        {children}
      </Form.Item>
    </FormFieldCell>
  );
}

interface Props {
  application: string;
  saved: boolean;
  disabled: boolean;
  model: ReportDefinition;
  sources?: ReportSource[];
  onChange: (model: ReportDefinition) => void;
}

export default function ReportFields({
  application,
  saved,
  disabled,
  model,
  sources,
  onChange,
}: Props) {
  const source = sources?.find((item) => item.objectKey === model.objectKey);
  const issue = sources && model.objectKey && dependencyIssue(model, source);
  const statuses = billStatusOptions(source?.workflow);
  const metrics = model.lines
    ? numericFields(
        source?.entries?.find((entry) => entry.id === model.lines?.entryId)?.fields ?? [],
      ).filter((field) => model.lines?.columns.includes(field.id))
    : source?.fields;
  const update = (next: Partial<ReportDefinition>) => onChange({ ...model, ...next });
  const groups = (
    model.grouping === 'STATUS'
      ? statuses
          .map((item) => item.value)
          .filter(
            (value) => !model.statuses.length || model.statuses.includes(value as ReportStatus),
          )
      : ['01月', '02月', '03月', '04月']
  ).map((key, index) => ({
    key,
    count: [12, 9, 18, 14][index]!,
    total: ['1200', '960', '1870', '1500'][index],
  }));
  return (
    <Flex gap="middle" vertical>
      <Form
        component="div"
        layout="vertical"
        variant="underlined"
        className="sm-edit-form"
        disabled={disabled}
      >
        <FormFieldGrid maxColumns={2}>
          <Field label="报表编码" required>
            <Input
              aria-label="报表编码"
              maxLength={30}
              disabled={disabled || saved}
              value={model.reportKey.slice(application.length + 1)}
              placeholder="小写字母开头，如 expense_total"
              onChange={(event) => update({ reportKey: application + '.' + event.target.value })}
            />
          </Field>
          <Field label="报表名称" required>
            <Input
              aria-label="报表名称"
              maxLength={60}
              value={model.name}
              onChange={(event) => update({ name: event.target.value })}
            />
          </Field>
          <Field label="来源单据" required>
            <Select
              aria-label="来源单据"
              value={model.objectKey || undefined}
              placeholder="选择已发布单据"
              showSearch={{ optionFilterProp: 'label' }}
              popupMatchSelectWidth={380}
              options={sources?.map((item) => ({
                value: item.objectKey,
                label: item.name + ' · ' + item.objectKey + ' · V' + item.version,
              }))}
              onChange={(key) => {
                const selected = sources?.find((item) => item.objectKey === key);
                if (selected) onChange(bindSource(model, selected));
              }}
            />
          </Field>
          <Field label="固定状态范围">
            <Select<ReportStatus[]>
              aria-label="固定状态范围"
              mode="multiple"
              maxTagCount="responsive"
              allowClear
              placeholder="不限制"
              value={model.statuses}
              options={statuses}
              disabled={disabled || !source}
              onChange={(value) => update({ statuses: value })}
            />
          </Field>
          {source && <LineFields source={source} model={model} onChange={onChange} />}
          <Field label={model.lines?.mode === 'PROGRESS' ? '原始数量' : '合计字段'}>
            <Select<string>
              aria-label="合计字段"
              allowClear
              disabled={
                disabled ||
                !source ||
                model.lines?.mode === 'ALLOCATION' ||
                model.lines?.mode === 'PROGRESS'
              }
              placeholder={model.lines ? '仅统计行数' : '仅统计单据数'}
              showSearch={{ optionFilterProp: 'label' }}
              value={model.fieldId ?? undefined}
              options={metrics?.map((item) => ({
                value: item.id,
                label:
                  item.name + ' · ' + (item.type === 'INTEGER' ? '整数' : item.scale + ' 位小数'),
              }))}
              onChange={(value) =>
                onChange(
                  bindValue(
                    model,
                    metrics?.find((item) => item.id === value),
                  ),
                )
              }
            />
          </Field>
          <Field label="计量单位">
            <Input
              aria-label="计量单位"
              maxLength={12}
              disabled={disabled || !model.fieldId}
              value={model.unit ?? ''}
              onChange={(event) => update({ unit: event.target.value })}
            />
          </Field>
          <Field label="分组方式" required>
            <Select
              aria-label="分组方式"
              value={model.grouping}
              options={[
                { label: '单据状态', value: 'STATUS' },
                { label: '业务月份', value: 'MONTH' },
              ]}
              onChange={(grouping) => update({ grouping })}
            />
          </Field>
          <Field label="默认期间" required>
            <Select
              aria-label="默认期间"
              value={model.period}
              options={[
                { label: '本月', value: 'MONTH' },
                { label: '本年', value: 'YEAR' },
              ]}
              onChange={(period) => update({ period })}
            />
          </Field>
        </FormFieldGrid>
      </Form>
      {!sources?.length && sources && (
        <Alert showIcon type="info" title="请先在本应用发布设计单据" />
      )}
      {issue && (
        <Alert
          showIcon
          type="warning"
          title={issue}
          action={
            source &&
            source.version !== model.sourceVersion && (
              <Button
                size="small"
                disabled={disabled}
                onClick={() => onChange(bindSource(model, source))}
              >
                从 V{model.sourceVersion} 更新至 V{source.version}
              </Button>
            )
          }
        />
      )}
      <Card size="small" title="图表预览（示例数据）">
        <ReportChart definition={model} groups={groups} />
        <Typography.Text type="secondary">
          按单头统计，业务日期和状态范围以实际查询为准。示例不读取业务数据。
        </Typography.Text>
      </Card>
    </Flex>
  );
}
