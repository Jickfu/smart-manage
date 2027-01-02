import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, Spin, Typography } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import AppModal from '@/domain/common/component/AppModal';
import BillPreview from '../billRuntime/BillPreview';
import type { BillDefinition } from '../billRuntime/types';
import { workspaceRoot } from '../appWorkspace/queryKeys';
import { billDesignApi } from './api';
import NewDesign from './NewDesign';
import { place } from './model';
import { billDesignKeys } from './queryKeys';
import { templateApi, type TemplateSource, type CopyTarget } from './templateApi';
import { inCoverage, type LibraryRow } from './templateLibrary';

interface Props {
  row: LibraryRow;
  source?: TemplateSource;
  preview: boolean;
  application?: string;
  workspaceGroupId?: string;
  onClose: () => void;
  onCreated: (key: string) => void;
}
export default function TemplateSourceDialog({
  row,
  source,
  preview,
  application,
  workspaceGroupId,
  onClose,
  onCreated,
}: Props) {
  const client = useQueryClient();
  const feedback = useOperationFeedback();
  const model = useQuery({
    queryKey: source ? billDesignKeys.source(source) : [...billDesignKeys.all, 'systemTemplate'],
    queryFn: ({ signal }) => templateApi.preview(source!, signal),
    enabled: !!source,
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const catalog = useQuery({
    queryKey: billDesignKeys.catalog(),
    queryFn: ({ signal }) => billDesignApi.catalog(signal),
    enabled: !preview,
    meta: { errorPresentation: 'local-initial' },
  });
  const list = useQuery({
    queryKey: billDesignKeys.list(),
    queryFn: ({ signal }) => billDesignApi.list(signal),
    enabled: !preview,
    meta: { errorPresentation: 'local-initial' },
  });
  const create = useMutation({
    mutationFn: async (command: BillDefinition | CopyTarget) => {
      if ('tables' in command)
        await templateApi.copy({ ...command, source: source!, workspaceGroupId });
      else await billDesignApi.save({ definition: command, workspaceGroupId });
      return command.objectKey;
    },
    onSuccess: (key) => {
      void client.invalidateQueries({ queryKey: billDesignKeys.list() });
      void client.invalidateQueries({ queryKey: workspaceRoot });
      if (source && 'number' in source)
        void client.invalidateQueries({ queryKey: billDesignKeys.templates() });
      feedback.success('草稿已创建');
      onCreated(key);
    },
    onError: (error) => feedback.fromError(error, '创建草稿失败'),
  });
  function newBlank(definition: BillDefinition) {
    if ('entries' in row && row.entries) {
      const result = place(
        definition,
        { kind: 'create', tool: 'EntryTable' },
        definition.layout.id,
      );
      if (typeof result === 'string') return feedback.warning(result);
      definition = result.definition;
    }
    create.mutate(definition);
  }
  const error =
    (source && getBlockingQueryError(model)) ||
    (!preview && (getBlockingQueryError(list) || getBlockingQueryError(catalog)));
  if (!error && (!source || model.data) && !preview && catalog.data && list.data) {
    const apps = catalog.data.apps.filter(
      (app) => !('coverage' in row) || inCoverage(row, app.domain + '.' + app.app),
    );
    const common = {
      application,
      objectKind: row.objectKind,
      list: list.data,
      catalog: { ...catalog.data, apps },
      onClose,
    };
    return source && model.data ? (
      <NewDesign
        {...common}
        copy={{
          definition: model.data.definition,
          pending: create.isPending,
          onCopy: (command) => create.mutate(command),
          summary: (
            <Typography.Paragraph type="secondary">
              {row.name} V{source.revision}　仅创建独立草稿，发布时建表。
              {model.data.dependencies.length > 0 && (
                <>依赖沿用当前环境的 {model.data.dependencies.join('、')}。</>
              )}
            </Typography.Paragraph>
          ),
        }}
      />
    ) : (
      <NewDesign
        {...common}
        initialStructure={'structure' in row ? row.structure : undefined}
        saving={create.isPending}
        onSubmit={newBlank}
      />
    );
  }
  return (
    <AppModal
      open
      width={preview ? 1180 : 560}
      resizable={preview}
      bodyMode={preview ? 'fixed' : undefined}
      title={row.name + (source ? ' V' + source.revision : '') + (preview ? ' · 预览' : '')}
      onCancel={onClose}
      footer={<Button onClick={onClose}>关闭</Button>}
    >
      {error ? (
        <RequestErrorState
          error={error}
          onRetry={() => {
            if (source) void model.refetch();
            if (!preview) {
              void list.refetch();
              void catalog.refetch();
            }
          }}
        />
      ) : null}
      {!error && preview && model.data && (
        <div className="sm-bd-preview">
          <BillPreview definition={model.data.definition} initialMode="add" onExit={onClose} />
        </div>
      )}
      {!error && (!preview || !model.data) && <Spin className="sm-bd-dialog-content" />}
    </AppModal>
  );
}
