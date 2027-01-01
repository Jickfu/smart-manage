import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import ReloadOutlined from '@ant-design/icons/ReloadOutlined';
import { Alert, Button, Flex, Spin, Table, Tabs, Tag, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import BillPreview from '../../billRuntime/BillPreview';
import { billDesignApi } from '../api';
import { billDesignKeys } from '../queryKeys';
import type { BillDesignDetail } from '../types';
import { HistoryList } from './HistoryList';
import { PhysicalStructure } from './PhysicalStructure';
import type { HistoryPreview, HistoryTarget, RestoreRequest } from './types';
import '../billDesign.css';

interface Props {
  objectKey: string;
  close: () => void;
  restore?: (detail: BillDesignDetail) => void;
  blocked?: string;
  version?: number;
}

export function HistoryDialog(props: Props) {
  const { objectKey, close, blocked, version } = props;
  const [target, setTarget] = useState<{ sourceVersion: number; review: boolean }>();
  const history = useQuery({
    queryKey: billDesignKeys.history(objectKey),
    queryFn: ({ signal }) => billDesignApi.history(objectKey, signal),
    gcTime: 0,
    meta: { errorPresentation: 'local' },
  });
  if (target) return <VersionViewer {...props} {...target} close={() => setTarget(undefined)} />;
  const warning =
    blocked ??
    (history.data && history.data.version !== version
      ? '草稿已更新，请刷新设计后再生成修正稿。'
      : undefined);
  return (
    <AppModal
      open
      bodyMode="fixed"
      resizable
      width={1080}
      title={'版本历史 · ' + objectKey}
      headerExtra={
        <Button
          type="text"
          aria-label="刷新版本历史"
          icon={<ReloadOutlined />}
          loading={history.isFetching}
          onClick={() => void history.refetch()}
        />
      }
      onCancel={close}
      footer={<Button onClick={close}>关闭</Button>}
    >
      <Flex className="sm-app-modal-content" vertical gap="small">
        {warning && <Alert showIcon type="warning" title={warning} />}
        {history.error && (
          <RequestErrorState error={history.error} onRetry={() => void history.refetch()} />
        )}
        {history.isPending && <Spin />}
        {history.data && !history.error && (
          <HistoryList
            history={history.data}
            preview={(sourceVersion) => setTarget({ sourceVersion, review: false })}
            restore={
              props.restore && !warning && !history.isFetching
                ? (sourceVersion) => setTarget({ sourceVersion, review: true })
                : undefined
            }
          />
        )}
      </Flex>
    </AppModal>
  );
}

export function VersionViewer({
  objectKey,
  sourceVersion,
  review,
  close,
  ...props
}: Props & HistoryTarget & { review?: boolean }) {
  const preview = useQuery({
    // 同一历史快照与不同草稿对比时，可采用路径和冲突并不相同。
    queryKey: billDesignKeys.historyPreview(objectKey, sourceVersion, props.version),
    queryFn: ({ signal }) => billDesignApi.historyPreview({ objectKey, sourceVersion }, signal),
    gcTime: 0,
    staleTime: Infinity,
    meta: { errorPresentation: 'local' },
  });
  if (preview.error || !preview.data)
    return (
      <AppModal
        open
        title={'历史版本 V' + sourceVersion}
        onCancel={close}
        footer={<Button onClick={close}>关闭</Button>}
      >
        {preview.error ? (
          <RequestErrorState error={preview.error} onRetry={() => void preview.refetch()} />
        ) : (
          <Spin />
        )}
      </AppModal>
    );
  return (
    <VersionDetails
      key={[sourceVersion, preview.data.version, preview.data.publishedVersion].join(':')}
      {...props}
      objectKey={objectKey}
      sourceVersion={sourceVersion}
      close={close}
      reviewing={!!preview.isFetching}
      review={review}
      data={preview.data}
    />
  );
}

function VersionDetails({
  objectKey,
  sourceVersion,
  data,
  review,
  reviewing,
  close,
  restore,
  version,
  blocked,
}: Props &
  HistoryTarget & {
    data: HistoryPreview;
    review?: boolean;
    reviewing: boolean;
  }) {
  // 只默认采用后端判定为安全的显示变更。与本地草稿冲突的路径必须逐项确认。
  const [paths, setPaths] = useState(() =>
    data.changes.filter((item) => item.action === 'HISTORY').map((item) => item.path),
  );
  const [tab, setTab] = useState(review ? 'changes' : 'preview');
  const [candidate, setCandidate] = useState<{
    request: RestoreRequest;
    draft: BillDesignDetail;
  }>();
  const simulate = useCommandMutation({
    mutationFn: billDesignApi.historyCandidate,
    onSuccess: (draft, request) => {
      setCandidate({ draft, request });
      setTab('candidate');
    },
  });
  const save = useCommandMutation({
    mutationFn: billDesignApi.restoreHistory,
    onSuccess: (detail) => restore?.(detail),
  });
  const busy = simulate.isPending || save.isPending;
  const stale = version !== data.version || !!blocked;
  const editable = !!restore && review && !stale;
  const disabled = busy || reviewing || !editable;
  const draft = {
    objectKey,
    sourceVersion,
    version: data.version,
    publishedVersion: data.publishedVersion,
    paths,
  };
  return (
    <AppModal
      open
      resizable
      bodyMode="fixed"
      width={1180}
      title={data.definition.name + ' · 历史版本 V' + sourceVersion}
      onCancel={() => {
        if (!busy) close();
      }}
      closeDisabled={busy}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            返回
          </Button>
          {editable && !candidate && (
            <Button
              type="primary"
              disabled={disabled || !paths.length}
              loading={simulate.isPending}
              onClick={() => simulate.mutate(draft)}
            >
              预览修正稿
            </Button>
          )}
          {editable && candidate && (
            <Button
              type="primary"
              disabled={disabled}
              loading={save.isPending}
              onClick={() => save.mutate(candidate.request)}
            >
              保存修正稿
            </Button>
          )}
        </>
      }
    >
      <Flex vertical gap="small" className="sm-app-modal-content">
        {review && stale && (
          <Alert showIcon type="warning" title={blocked ?? '草稿版本已变化，请刷新后重新核对'} />
        )}
        <Typography.Text type="secondary">
          当前生效 V{data.publishedVersion} · 已保存草稿 {data.version} ·
          保存修正稿只更新草稿，发布后才会生效。
        </Typography.Text>
        <Tabs
          activeKey={tab}
          onChange={setTab}
          items={[
            {
              key: 'preview',
              label: '历史预览',
              children: (
                <div className="sm-bd-preview">
                  <BillPreview definition={data.definition} initialMode="add" />
                </div>
              ),
            },
            {
              key: 'changes',
              label: '可采用的变更（' + data.changes.length + '）',
              children: (
                <Flex vertical gap="small">
                  {editable && (
                    <Typography.Text type="secondary">
                      勾选项采用历史值，未勾选项保留草稿。调整范围后需重新预览。
                    </Typography.Text>
                  )}
                  <Table
                    size="small"
                    rowKey="path"
                    pagination={false}
                    scroll={{ x: 860 }}
                    dataSource={data.changes}
                    rowSelection={
                      editable
                        ? {
                            selectedRowKeys: paths,
                            getCheckboxProps: () => ({ disabled: busy || reviewing }),
                            onChange: (keys) => {
                              setPaths(keys.map(String));
                              setCandidate(undefined);
                            },
                          }
                        : undefined
                    }
                    locale={{ emptyText: '没有可采用的显示变更' }}
                    columns={[
                      { title: '位置 / 属性', dataIndex: 'label', width: 220 },
                      { title: '当前正式版', dataIndex: 'base' },
                      { title: '本地草稿', dataIndex: 'local' },
                      { title: '历史值', dataIndex: 'incoming' },
                      {
                        title: '核对',
                        width: 110,
                        render: (_value, row) =>
                          row.action === 'CONFLICT' ? (
                            <Tag color="warning">本地有修改</Tag>
                          ) : (
                            '可采用'
                          ),
                      },
                    ]}
                  />
                </Flex>
              ),
            },
            {
              key: 'physical',
              label: '物理结构',
              children: <PhysicalStructure items={data.physical} />,
            },
            ...(editable && candidate
              ? [
                  {
                    key: 'candidate',
                    label: '修正稿预览',
                    children: (
                      <div className="sm-bd-preview">
                        <BillPreview definition={candidate.draft.definition} initialMode="add" />
                      </div>
                    ),
                  },
                ]
              : []),
          ]}
        />
      </Flex>
    </AppModal>
  );
}
