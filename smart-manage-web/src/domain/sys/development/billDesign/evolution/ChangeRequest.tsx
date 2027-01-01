import { useState } from 'react';
import { Alert, Button, Flex, Form, Input, InputNumber, Switch, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { isMultiple } from '../../billRuntime/billValues';
import type { BillDefinition, BillEntity, BillField } from '../../billRuntime/types';
import type { Fill } from '../../delivery/evolution';
import { validTable } from '../../delivery/validTable';
import { useReferenceCatalog } from '../useReferenceCatalog';
import { acceptsDraftValue } from '../designOptions';
import { FillSettings } from './FillSettings';

export type ChangeTarget = { entity: BillEntity; field?: BillField };

type Props = ChangeTarget & {
  definition: BillDefinition;
  installed: BillDefinition;
  fills?: Fill[] | null;
  canFill: boolean;
  close: () => void;
  apply: (next: BillDefinition, fills: Fill[]) => void;
};

export default function ChangeRequest({
  definition,
  installed,
  entity,
  field,
  fills,
  canFill,
  close,
  apply,
}: Props) {
  const feedback = useOperationFeedback();
  const original = installed.entities.find((item) => item.id === entity.id);
  const previous = original?.fields.find((item) => item.id === field?.id);
  const [table, setTable] = useState(entity.tableName ?? '');
  const [column, setColumn] = useState(field?.column ?? '');
  const [required, setRequired] = useState(!!field?.required);
  const [precision, setPrecision] = useState<number | null>(field?.precision ?? 16);
  const [scale, setScale] = useState<number | null>(field?.scale ?? 2);
  const [fill, setFill] = useState(() => fills?.find((item) => item.fieldId === field?.id));
  const decimal = field?.type === 'DECIMAL';
  // 已发布实体的新列允许主动补齐，旧列只有本次由可空改为保存必填时才涉及存量值。
  const needsValues = field && !!original && (!previous || (!previous.required && required));
  const billReference = field?.type === 'REFERENCE' && field.target === 'BILL';
  const catalog = useReferenceCatalog(!!needsValues && canFill && billReference);
  const masterReference = catalog.records.some(
    (item) => item.objectKey === field?.objectRef?.objectKey && item.objectKind === 'MASTER_DATA',
  );
  // 普通单据、人员或组织不能以固定编号或复制内部 ID 的方式补写。
  const mayFill =
    needsValues &&
    !definition.masterData &&
    definition.operations.includes('save') &&
    installed.operations.includes('save') &&
    !definition.sourceLockedFields?.includes(field.id) &&
    !installed.sourceLockedFields?.includes(field.id) &&
    acceptsDraftValue(field) &&
    (!previous || acceptsDraftValue(previous)) &&
    !isMultiple(field) &&
    field.type !== 'USER' &&
    field.type !== 'ORG' &&
    (field.type !== 'REFERENCE' || field.target === 'BASIC' || masterReference);
  const otherTargets = new Set(fills?.map((item) => item.fieldId));
  for (const source of original?.fields ?? []) {
    if (!source.required && entity.fields.some((item) => item.id === source.id && item.required))
      otherTargets.add(source.id);
  }
  const sources = (original?.fields ?? []).filter(
    (item) => item.id !== field?.id && !isMultiple(item) && !otherTargets.has(item.id),
  );
  function update() {
    const next = structuredClone(definition);
    const section = next.entities.find((item) => item.id === entity.id)!;
    const declarations = [...(fills ?? [])];
    if (!field) {
      if (!validTable(definition.objectKey.split('.')[0], table))
        return feedback.warning('请核对表名的领域前缀和长度');
      if (next.entities.some((item) => item.id !== entity.id && item.tableName === table))
        return feedback.warning('物理表名不能重复');
      section.tableName = table;
    } else {
      const target = section.fields.find((item) => item.id === field.id)!;
      if (!/^[a-z][a-z0-9_]{0,49}$/.test(column))
        return feedback.warning(
          '物理列名须以小写字母开头，只能包含小写字母、数字或下划线，最多 50 位',
        );
      if (section.fields.some((item) => item.id !== field.id && item.column === column))
        return feedback.warning('同一实体中的列名不能重复');
      target.column = column;
      target.required = required;
      if (decimal) {
        const oldScale = previous ? (previous.scale ?? 2) : 0;
        const oldInteger = previous ? (previous.precision ?? 16) - oldScale : 0;
        if (
          precision == null ||
          scale == null ||
          precision < 1 ||
          precision > 18 ||
          scale > 8 ||
          scale < oldScale ||
          precision - scale < oldInteger
        )
          return feedback.warning(
            '整数位和小数位不能缩减，总位数为 1 至 18，小数位最多 8 位且不能超过总位数',
          );
        target.precision = precision;
        target.scale = scale;
      }
      const index = declarations.findIndex((item) => item.fieldId === field.id);
      if (index >= 0) declarations.splice(index, 1);
      if (needsValues && fill) {
        if (!canFill) return feedback.warning('缺少存量数据处理权限');
        if (!mayFill) return feedback.warning('请先核对该字段是否支持存量回填');
        if (fill.mode === 'FIELD' && !fill.sources?.[0]) return feedback.warning('请选择来源字段');
        if (fill.mode !== 'FIELD' && !fill.value?.trim())
          return feedback.warning('请填写回填值或选择计算公式');
        if (fill.mode === 'FORMULA' && fill.sources?.some((item) => !item))
          return feedback.warning('请核对公式参数');
        declarations.push(fill);
      }
    }
    apply(next, declarations);
  }
  return (
    <AppModal
      open
      width={640}
      title={'申请变更 · ' + (field?.name ?? entity.name)}
      onCancel={close}
      footer={
        <>
          <Button onClick={close}>取消</Button>
          <Button type="primary" onClick={update}>
            应用到草稿
          </Button>
        </>
      }
    >
      <Flex vertical gap="small" className="sm-bd-dialog-content">
        <Typography.Text type="secondary">
          {definition.objectKey}　{entity.name}（{entity.key}）
          {field && '　' + field.name + '（' + field.key + '）'}
        </Typography.Text>
        {field && original && !previous?.required && (
          <Alert
            showIcon
            type="info"
            title="保存必填会核对全部存量记录"
            description="仅要求今后提交时填写，可使用字段规则的「提交必填」。回填只补齐允许修改的空值，不改写已提交或审批中的记录。"
          />
        )}
        <Form className="sm-edit-form" layout="vertical" component="div" variant="underlined">
          <FormFieldGrid maxColumns={2}>
            {field ? (
              <>
                <FormFieldCell>
                  <Form.Item
                    className="sm-edit-field-content"
                    label="物理列"
                    required
                    extra={previous && '已发布 ' + previous.column}
                  >
                    <Input
                      aria-label="变更物理列"
                      maxLength={50}
                      value={column}
                      onChange={(event) => setColumn(event.target.value)}
                    />
                  </Form.Item>
                </FormFieldCell>
                <FormFieldCell>
                  <Form.Item className="sm-edit-field-content" label="保存必填">
                    <Switch
                      aria-label="保存必填"
                      disabled={!!previous?.required}
                      checked={required}
                      onChange={setRequired}
                    />
                  </Form.Item>
                </FormFieldCell>
                {decimal && (
                  <>
                    <FormFieldCell>
                      <Form.Item className="sm-edit-field-content" required label="总位数">
                        <InputNumber
                          aria-label="变更总位数"
                          precision={0}
                          min={previous ? (previous.precision ?? 16) : 1}
                          max={18}
                          value={precision}
                          onChange={setPrecision}
                        />
                      </Form.Item>
                    </FormFieldCell>
                    <FormFieldCell>
                      <Form.Item className="sm-edit-field-content" required label="小数位数">
                        <InputNumber
                          aria-label="变更小数位数"
                          precision={0}
                          min={previous ? (previous.scale ?? 2) : 0}
                          max={8}
                          value={scale}
                          onChange={setScale}
                        />
                      </Form.Item>
                    </FormFieldCell>
                  </>
                )}
                {mayFill && canFill && (
                  <FillSettings field={field} sources={sources} value={fill} change={setFill} />
                )}
                {needsValues && canFill && !mayFill && (
                  <FormFieldCell fullWidth>
                    {catalog.error ? (
                      <Button type="link" onClick={catalog.refresh}>
                        无法核对资料类型，重新加载
                      </Button>
                    ) : (
                      <Typography.Text type="secondary">
                        {catalog.loading
                          ? '正在核对资料类型'
                          : '本字段不支持自动回填。设为保存必填前，需先在业务页面补齐空值。'}
                      </Typography.Text>
                    )}
                    {fill && (
                      <Button type="link" onClick={() => setFill(undefined)}>
                        清除原回填配置
                      </Button>
                    )}
                  </FormFieldCell>
                )}
              </>
            ) : (
              <FormFieldCell fullWidth>
                <Form.Item
                  className="sm-edit-field-content"
                  required
                  label="物理表"
                  extra={'已发布 ' + original?.tableName}
                >
                  <Input
                    aria-label="变更物理表"
                    value={table}
                    maxLength={50}
                    onChange={(event) => setTable(event.target.value)}
                  />
                </Form.Item>
              </FormFieldCell>
            )}
          </FormFieldGrid>
        </Form>
        <Typography.Text type="secondary">
          此处只调整设计内容，保存草稿并完成预检发布后生效。
        </Typography.Text>
      </Flex>
    </AppModal>
  );
}
