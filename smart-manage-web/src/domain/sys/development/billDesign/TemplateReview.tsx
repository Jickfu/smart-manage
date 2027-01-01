import { useMemo, useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, Checkbox, Flex, Form, Select, Spin, Table, Typography } from 'antd';
import { FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { EntityTableFields } from './EntityTableFields';
import { entityTables } from './templateLibrary';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import AppModal from '@/domain/common/component/AppModal';
import type { BillDefinition } from '../billRuntime/types';
import { workspaceRoot } from '../appWorkspace/queryKeys';
import { templatePathTitle } from './designDiff';
import { billDesignKeys } from './queryKeys';
import { templateApi, type ConflictChoices, type TemplateChange } from './templateApi';

interface Props {
  definition: BillDefinition;
  version: number;
  editable: boolean;
  onApplied: () => void;
  onClose: () => void;
}
type Resolution = {
  revision: number | null | undefined;
  choices: ConflictChoices;
  tableNames: Record<string, string>;
};
export default function TemplateReview({
  definition,
  version,
  editable,
  onApplied,
  onClose,
}: Props) {
  const feedback = useOperationFeedback();
  const client = useQueryClient();
  const [conflictsOnly, setConflictsOnly] = useState(false);
  const [resolution, setResolution] = useState<Resolution>();
  const localLabel = useMemo(() => templatePathTitle(definition), [definition]);
  const local = { objectKey: definition.objectKey, version };
  const review = useQuery({
    queryKey: billDesignKeys.review(local),
    queryFn: ({ signal }) => templateApi.review(local, signal),
    gcTime: 0,
    staleTime: Infinity,
    meta: { errorPresentation: 'local' },
  });
  const apply = useMutation({
    mutationFn: templateApi.apply,
    onSuccess: () => {
      feedback.success('模板更新已合入草稿，发布后生效');
      void client.invalidateQueries({ queryKey: billDesignKeys.list() });
      void client.invalidateQueries({ queryKey: workspaceRoot });
      onApplied();
    },
    onError: (error) => feedback.fromError(error, '合入模板失败'),
  });
  const data = review.data;
  // 目录刷新后同一路径可能对应另一版模板的冲突，不沿用之前的处理意见和分录表名。
  const revision = data?.revision;
  const { choices, tableNames }: Resolution =
    resolution && resolution.revision === revision
      ? resolution
      : { revision, choices: {}, tableNames: {} };
  function label(path: string) {
    const added = data?.newTables.find((section) => path === 'entities[' + section.id + ']');
    return added ? '分录 / ' + added.name : localLabel(path);
  }
  const details = entityTables(
    definition.objectKey.split('.')[0],
    definition.entities.map((section) => section.tableName),
    data?.newTables.filter(
      (section) => !section.conflictPath || choices[section.conflictPath] === 'TEMPLATE',
    ) ?? [],
    tableNames,
  );
  const conflicts = data?.changes.filter((change) => change.action === 'CONFLICT') ?? [];
  const missing = conflicts.filter((change) => !choices[change.path]).length;
  const busy = apply.isPending;
  return (
    <AppModal
      open
      title="模板来源与更新"
      width={data?.revision ? 1100 : 560}
      onCancel={() => {
        if (!busy) onClose();
      }}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            {data?.revision && editable ? '取消' : '关闭'}
          </Button>
          {data?.revision && editable && !review.error && (
            <Button
              type="primary"
              disabled={
                review.isFetching || missing > 0 || details.some((section) => section.error)
              }
              loading={busy}
              onClick={() =>
                apply.mutate({
                  ...local,
                  revision: data.revision!,
                  choices,
                  tables: Object.fromEntries(
                    details.map((section) => [section.id, section.target]),
                  ),
                })
              }
            >
              合入草稿
            </Button>
          )}
        </>
      }
    >
      {review.error ? (
        <RequestErrorState error={review.error} onRetry={() => void review.refetch()} />
      ) : (
        <Flex className="sm-bd-dialog-content" vertical gap={12}>
          {!data ? (
            <Spin />
          ) : (
            <>
              {data.sourceKey && (
                <Typography.Text>
                  创建来源　{data.sourceKey} V{data.publishedVersion}
                </Typography.Text>
              )}
              {data.number && (
                <Typography.Text>
                  业务模板　{data.number}　{data.adopted ? '已采用 V' + data.adopted : '尚未发布'}
                  {data.pending ? '　待发布 V' + data.pending : ''}
                  {data.revision ? '　可更新至 V' + data.revision : ''}
                </Typography.Text>
              )}
              {data.message ? (
                <Typography.Text type="secondary">{data.message}</Typography.Text>
              ) : (
                <>
                  <Flex align="center" justify="space-between">
                    <Typography.Text type="secondary">
                      合入只更新草稿，完成发布后才采用新版本。
                    </Typography.Text>
                    <Checkbox
                      checked={conflictsOnly}
                      onChange={(event) => setConflictsOnly(event.target.checked)}
                    >
                      只看冲突（待处理 {missing} / {conflicts.length}）
                    </Checkbox>
                  </Flex>
                  {details.length > 0 && (
                    <Form
                      className="sm-edit-form"
                      layout="vertical"
                      variant="underlined"
                      component="div"
                    >
                      <FormFieldGrid maxColumns={2}>
                        <EntityTableFields
                          details={details}
                          showErrors
                          disabled={!editable || busy}
                          onChange={(id, value) =>
                            setResolution({
                              revision,
                              choices,
                              tableNames: { ...tableNames, [id]: value },
                            })
                          }
                        />
                      </FormFieldGrid>
                    </Form>
                  )}
                  <Table<TemplateChange>
                    size="small"
                    rowKey="path"
                    dataSource={conflictsOnly ? conflicts : data.changes}
                    pagination={{ pageSize: 8, hideOnSinglePage: true, showSizeChanger: false }}
                    locale={{
                      emptyText: conflictsOnly ? '没有冲突' : '模板内容一致，可直接合入新版本',
                    }}
                    expandable={{
                      expandedRowRender: (row) => (
                        <Flex vertical gap={4}>
                          <Typography.Text type="secondary">{row.path}</Typography.Text>
                          <Typography.Text>原模板　{row.base}</Typography.Text>
                          <Typography.Text>本地草稿　{row.local}</Typography.Text>
                          <Typography.Text>新模板　{row.incoming}</Typography.Text>
                        </Flex>
                      ),
                    }}
                    columns={[
                      {
                        title: '位置 / 属性',
                        width: 218,
                        ellipsis: true,
                        render: (_, item) => label(item.path),
                      },
                      { title: '原模板', dataIndex: 'base', ellipsis: true },
                      { title: '本地草稿', dataIndex: 'local', ellipsis: true },
                      { title: '新模板', dataIndex: 'incoming', ellipsis: true },
                      {
                        title: '处理方式',
                        width: 152,
                        render: (_, item) =>
                          item.action === 'CONFLICT' ? (
                            <Select<'LOCAL' | 'TEMPLATE'>
                              aria-label={'处理冲突 ' + label(item.path)}
                              size="small"
                              placeholder="请选择"
                              disabled={!editable || busy}
                              status={choices[item.path] ? undefined : 'warning'}
                              value={choices[item.path]}
                              onChange={(value) =>
                                setResolution({
                                  revision,
                                  choices: { ...choices, [item.path]: value },
                                  tableNames,
                                })
                              }
                              options={[
                                { value: 'LOCAL', label: '保留本地' },
                                { value: 'TEMPLATE', label: '采用模板' },
                              ]}
                            />
                          ) : (
                            { LOCAL: '保留本地', TEMPLATE: '采用模板', SAME: '内容一致' }[
                              item.action
                            ]
                          ),
                      },
                    ]}
                  />
                </>
              )}
            </>
          )}
        </Flex>
      )}
    </AppModal>
  );
}
