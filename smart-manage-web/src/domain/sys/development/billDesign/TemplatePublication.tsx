import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Form, Input, Radio, Select, Typography } from 'antd';
import { FormFieldGrid, FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import AppModal from '@/domain/common/component/AppModal';
import { billDesignKeys } from './queryKeys';
import { templateApi, coverages, type BillTemplate } from './templateApi';
import type { BillDesignSummary } from './types';

export default function TemplatePublication({
  design,
  onClose,
}: {
  design: Pick<BillDesignSummary, 'objectKey' | 'name' | 'publishedVersion'>;
  onClose: () => void;
}) {
  const feedback = useOperationFeedback();
  const client = useQueryClient();
  const templates = useQuery({
    queryKey: billDesignKeys.templates(),
    queryFn: ({ signal }) => templateApi.list(signal),
    meta: { errorPresentation: 'local' },
  });
  const [current, setCurrent] = useState<BillTemplate>();
  const [name, setName] = useState(design.name);
  const [number, setNumber] = useState('');
  const [description, setDescription] = useState('');
  const [coverage, setCoverage] = useState<BillTemplate['coverage']>('APPLICATION');
  const [submitted, setSubmitted] = useState(false);
  const available =
    templates.data?.filter((row) => row.sourceKey === design.objectKey && row.enabled) ?? [];
  const publish = useMutation({
    mutationFn: templateApi.publish,
    onSuccess: () => {
      feedback.success('已发布模板 V' + ((current?.revision ?? 0) + 1));
      void client.invalidateQueries({ queryKey: billDesignKeys.templates() });
      onClose();
    },
    onError: (error) => feedback.fromError(error, '发布模板失败'),
  });
  function select(value: string) {
    // 将并发版本和当前编辑内容一并固定，目录自动刷新时不使用新版本覆盖其他人的修改。
    const template = available.find((item) => item.number === value);
    setCurrent(template);
    setNumber(template?.number ?? '');
    setName(template?.name ?? design.name);
    setDescription(template?.description ?? '');
    setCoverage(template?.coverage ?? 'APPLICATION');
    setSubmitted(false);
  }
  const validNumber = /^[a-z][a-z0-9_]{0,39}$/.test(number);
  function submit() {
    setSubmitted(true);
    if (!validNumber || !name.trim()) return;
    publish.mutate({
      name: name.trim(),
      number,
      description: description.trim(),
      coverage,
      version: current?.version,
      sourceKey: design.objectKey,
      publishedVersion: design.publishedVersion,
    });
  }
  return (
    <AppModal
      open
      title="保存为业务模板"
      width={560}
      onCancel={() => {
        if (!publish.isPending) onClose();
      }}
      footer={
        <>
          <Button disabled={publish.isPending} onClick={onClose}>
            取消
          </Button>
          <Button
            type="primary"
            loading={publish.isPending}
            disabled={!templates.data || !!templates.error}
            onClick={submit}
          >
            发布模板
          </Button>
        </>
      }
    >
      {templates.error ? (
        <RequestErrorState error={templates.error} onRetry={() => void templates.refetch()} />
      ) : (
        <Form
          layout="vertical"
          variant="underlined"
          component="div"
          className="sm-edit-form sm-bd-create"
        >
          <Typography.Paragraph type="secondary">
            取自 {design.objectKey} 的已发布版本 V{design.publishedVersion}
            ，未发布的草稿修改不会包含在模板中。
          </Typography.Paragraph>
          <FormFieldGrid maxColumns={2}>
            <FormFieldCell fullWidth>
              <Form.Item className="sm-edit-field-content" label="发布方式">
                <Select
                  aria-label="发布方式"
                  value={current?.number ?? ''}
                  loading={templates.isPending}
                  options={[
                    { label: '创建新模板', value: '' },
                    ...available.map((row) => ({
                      label:
                        row.name +
                        ' · ' +
                        row.number +
                        (row.publishedVersion >= design.publishedVersion
                          ? '（已使用该发布版）'
                          : ' · 发布 V' + (row.revision + 1)),
                      value: row.number,
                      disabled: row.publishedVersion >= design.publishedVersion,
                    })),
                  ]}
                  onChange={select}
                />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                required
                label="模板名称"
                validateStatus={submitted && !name.trim() ? 'error' : undefined}
                help={submitted && !name.trim() ? '请填写模板名称' : undefined}
              >
                <Input
                  aria-label="模板名称"
                  maxLength={100}
                  value={name}
                  onChange={(event) => setName(event.target.value)}
                />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                required
                label="模板编码"
                validateStatus={submitted && !validNumber ? 'error' : undefined}
                help={
                  submitted && !validNumber
                    ? '以小写字母开头，仅使用小写字母、数字和下划线'
                    : undefined
                }
              >
                <Input
                  aria-label="模板编码"
                  maxLength={40}
                  disabled={!!current}
                  value={number}
                  onChange={(event) => setNumber(event.target.value)}
                />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell fullWidth>
              <Form.Item className="sm-edit-field-content" label="可用范围" required>
                <Radio.Group
                  value={coverage}
                  options={Object.entries(coverages).map(([value, label]) => ({ value, label }))}
                  onChange={(event) => setCoverage(event.target.value)}
                />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell fullWidth>
              <Form.Item className="sm-edit-field-content" label="模板说明">
                <Input.TextArea
                  aria-label="模板说明"
                  maxLength={500}
                  value={description}
                  rows={3}
                  onChange={(event) => setDescription(event.target.value)}
                />
              </Form.Item>
            </FormFieldCell>
          </FormFieldGrid>
        </Form>
      )}
    </AppModal>
  );
}
