import { useState, type ReactNode } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Flex, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import ListPage from '@/domain/common/page/list/ListPage';
import { useLocalList } from '@/domain/common/page/list/useLocalList';
import { appWorkspaceApi } from '../appWorkspace/api';
import type { WorkspaceAccess } from '../appWorkspace/useWorkspaceAccess';
import { formulaKeys, useFunctions } from './useFunctions';
import { scalarLabel, versionSignature, type FormulaSignature, type FormulaVersion } from './types';
import FormulaEditor, { type EditorSelection } from './FormulaEditor';

interface Props {
  active: boolean;
  toolbarContext: ReactNode;
  access: WorkspaceAccess['formulas'];
}
interface Row extends FormulaSignature {
  entry?: FormulaVersion;
}
const providers = { BUILTIN: '内置', JAVA: 'Java', SCRIPT: '部署脚本', FORMULA: '在线公式' };
const status = (row: Row) => (row.entry ? (row.entry.released ? '已发布' : '草稿') : '已登记');
function enumFeature(label: string, values: string[]) {
  return {
    label,
    filter: { type: 'enum' as const, options: values.map((value) => ({ label: value, value })) },
  };
}
export default function FormulaLibrary({ active, toolbarContext, access }: Props) {
  const client = useQueryClient();
  const list = useLocalList();
  const confirm = useOperationConfirm();
  const [selection, setSelection] = useState<EditorSelection>();
  const functions = useFunctions(active);
  const versions = useQuery({
    queryKey: formulaKeys.versions,
    queryFn: ({ signal }) => appWorkspaceApi.formulas(signal),
    enabled: active,
    meta: { errorPresentation: 'local-initial' },
    refetchOnMount: 'always',
  });
  const release = useCommandMutation({
    mutationFn: appWorkspaceApi.publishFormula,
    successMessage: '公式已发布',
    onSuccess: async () => {
      await Promise.all(
        [formulaKeys.catalog, formulaKeys.versions].map((queryKey) =>
          client.invalidateQueries({ queryKey }),
        ),
      );
    },
  });
  const entries = versions.data ?? [];
  const catalog = functions.data ?? [];
  const rows: Row[] = [
    ...entries.map((entry) => ({ ...versionSignature(entry.definition), entry })),
    ...catalog.filter((item) => item.kind !== 'FORMULA'),
  ];
  const filtered = rows.filter(
    (row) =>
      list.matchesEnum('kind', providers[row.kind]) &&
      list.matchesEnum('returnType', scalarLabel(row.returnType)) &&
      list.matchesEnum('status', status(row)) &&
      [row.name, row.key, row.group, row.description ?? '', row.formula?.expression ?? ''].some(
        list.matches,
      ),
  );
  function refresh() {
    if (versions.isEnabled) void versions.refetch();
    if (functions.isEnabled) void functions.refetch();
  }
  function publish(entry: FormulaVersion) {
    void confirm({
      title: '发布公式',
      type: 'warning',
      description:
        '发布“' +
        entry.definition.name +
        '”第 ' +
        entry.revision +
        ' 版前将重新试算。发布后本版不可修改，已绑定的旧版本保持不变。',
      onConfirm: async () => {
        await release.mutateAsync(entry);
      },
    });
  }
  function open(row: Row, next = false) {
    const previous = next
      ? row.entry
      : entries.find(
          (item) =>
            row.entry &&
            item.number === row.entry.number &&
            item.revision === row.entry.revision - 1,
        );
    setSelection({ item: row, entry: row.entry, previous, next });
  }
  const columns: ColumnsType<Row> = [
    {
      title: '编码',
      dataIndex: 'key',
      width: 235,
      ellipsis: true,
      render: (_, row) => (
        <Button type="link" size="small" onClick={() => open(row)}>
          {row.key}
        </Button>
      ),
    },
    { title: '名称', dataIndex: 'name', width: 150, ellipsis: true },
    {
      title: '提供方',
      dataIndex: 'kind',
      width: 105,
      ellipsis: true,
      render: (_, row) => providers[row.kind],
    },
    {
      title: '状态',
      key: 'status',
      width: 95,
      ellipsis: true,
      render: (_, row) => (
        <Tag color={status(row) === '草稿' ? 'warning' : 'success'}>{status(row)}</Tag>
      ),
    },
    {
      title: '参数',
      width: 285,
      ellipsis: true,
      render: (_, row) =>
        row.parameters.map((item) => item.name + '（' + scalarLabel(item.type) + '）').join('、'),
    },
    { title: '返回类型', dataIndex: 'returnType', width: 110, ellipsis: true, render: scalarLabel },
    { title: '说明', dataIndex: 'description', width: 224, ellipsis: true },
    {
      title: '操作',
      fixed: 'right',
      width: 170,
      ellipsis: true,
      render: (_, row) => {
        const entry = row.entry;
        const latest =
          entry &&
          !entries.some((item) => item.number === entry.number && item.revision > entry.revision);
        const editable = entry && !entry.released && access.save;
        return (
          <Flex>
            <Button type="link" size="small" onClick={() => open(row)}>
              {editable ? '编辑' : access.simulate ? '试算' : '查看'}
            </Button>
            {entry && !entry.released && access.publish && (
              <Button
                type="link"
                size="small"
                disabled={release.isPending}
                onClick={() => publish(entry)}
              >
                发布
              </Button>
            )}
            {entry?.released && latest && access.save && (
              <Button type="link" size="small" onClick={() => open(row, true)}>
                创建新版
              </Button>
            )}
          </Flex>
        );
      },
    },
  ];
  return (
    <>
      <ListPage<Row>
        title="应用开发"
        {...list.listProps(filtered)}
        toolbarContext={toolbarContext}
        toolbarActions={[
          ...(access.save
            ? [{ key: 'createFormula', label: '新建公式', onClick: () => setSelection({}) }]
            : []),
          { builtin: 'refresh' },
        ]}
        quickSearchPlaceholder="搜索名称、编码、表达式或说明"
        loading={functions.isFetching || versions.isFetching}
        error={getBlockingQueryError(versions) ?? getBlockingQueryError(functions)}
        onRetry={refresh}
        onRefresh={refresh}
        columnFeatures={{
          kind: enumFeature('提供方', Object.values(providers)),
          status: enumFeature('状态', ['已登记', '草稿', '已发布']),
          returnType: enumFeature('返回类型', [
            ...new Set(rows.map((item) => scalarLabel(item.returnType))),
          ]),
        }}
        rowKey="key"
        columns={columns}
        tableNotice={{
          key: 'formulas',
          title:
            '函数目录在应用间共享。点击编码查看参数、依赖及试算用例。在线公式发布后可用于单据规则和转换映射。',
          closable: true,
        }}
      />
      {selection && (
        <FormulaEditor
          selection={selection}
          functions={catalog}
          access={access}
          onClose={() => setSelection(undefined)}
        />
      )}
    </>
  );
}
