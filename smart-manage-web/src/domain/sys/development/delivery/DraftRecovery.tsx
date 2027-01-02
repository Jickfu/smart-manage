import { useLayoutEffect, useRef, useState } from 'react';
import { Alert, Button, Flex, Table, Typography } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { downloadDesignFile } from './designFile';

type Version = { version: number; publishedVersion: number };
type Snapshot<Model> = Version & { definition: Model; released?: Model | null };
type Options<Model extends object> = {
  saved: Version;
  disabled: boolean;
  dirty: boolean;
  read: (signal: AbortSignal) => Promise<Snapshot<Model>>;
  restore?: (definition: Model) => void;
  backup?: { name: string; content: (definition: Model) => object };
};

const titles: Record<string, string> = {
  name: '名称',
  title: '标题',
  footer: '页脚',
  watermark: '水印',
  enabled: '启用',
  preferred: '默认模板',
  paper: '纸张',
  landscape: '横向',
  margin: '边距',
  fontSize: '字号',
  rowHeight: '行高',
  repeatHeader: '重复表头',
  pagePerBill: '每单另起一页',
  pagePerGroup: '分组换页',
  hideEmpty: '隐藏空表',
  subtotal: '小计',
  head: '单头字段',
  entryId: '父分录',
  columns: '分录列',
  childId: '子分录',
  children: '子表列',
  widths: '列宽',
  barcodeField: '条码字段',
  qrField: '二维码字段',
  logoPng: '页眉图片',
  sourceVersion: '来源版本',
  sourceKey: '来源',
  rule: '转换设置',
  source: '源单快照',
  target: '目标快照',
  fieldId: '指标字段',
  fieldType: '字段类型',
  scale: '精度',
  unit: '单位',
  grouping: '分组',
  statuses: '单据状态',
  period: '期间',
  lines: '明细配置',
  cards: '首页卡片',
};

function describe(key: string, value: unknown) {
  if (value === null || value === undefined || value === '') return '—';
  if (key === 'logoPng') return '已设置图片';
  if (typeof value === 'boolean') return value ? '是' : '否';
  if (Array.isArray(value) && value.every((item) => typeof item === 'string'))
    return value.join('、') || '—';
  if (typeof value === 'object') return Array.isArray(value) ? value.length + ' 项' : '配置有差异';
  return String(value);
}

type Difference = { key: string; name: string; draft: string; released: string };

/** 同样数量的卡片、映射和列宽也可能已变更。保留具体层级和下标，不直接输出整份对象快照。 */
function draftChanges(saved: object, released: object, path: string[] = []): Difference[] {
  const draft = new Map<string, unknown>(Object.entries(saved));
  const current = new Map<string, unknown>(Object.entries(released));
  return [...new Set([...draft.keys(), ...current.keys()])].flatMap((key) => {
    const left = draft.get(key),
      right = current.get(key);
    if (JSON.stringify(left) === JSON.stringify(right)) return [];
    const field = Object.hasOwn(titles, key) ? titles[key]! : key;
    const label = Array.isArray(saved) ? '第' + (Number(key) + 1) + '项' : field;
    const location = [...path, label];
    if (
      left &&
      right &&
      typeof left === 'object' &&
      typeof right === 'object' &&
      !(
        Array.isArray(left) &&
        Array.isArray(right) &&
        [...left, ...right].every((value) => typeof value === 'string')
      )
    )
      return draftChanges(left, right, location);
    return [
      {
        key: JSON.stringify([...path, key]),
        name: location.join(' / '),
        draft: describe(key, left),
        released: describe(key, right),
      },
    ];
  });
}

/** 每次比较、备份及确认载入都从有权的详情接口取数，不把打开时的旧快照当作当前正式版。 */
export default function DraftRecovery<Model extends object>(props: Options<Model>) {
  const { saved, disabled, dirty, read, restore, backup } = props;
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const [snapshot, setSnapshot] = useState<Snapshot<Model>>();
  const [pending, setPending] = useState(false);
  const active = useRef<Options<Model> | null>(null);
  const request = useRef<AbortController | null>(null);
  useLayoutEffect(() => {
    active.current = props;
    return () => {
      active.current = null;
    };
  });
  useLayoutEffect(() => () => request.current?.abort(), []);
  async function fetchCurrent(apply: (current: Snapshot<Model> & { released: Model }) => void) {
    if (request.current || !active.current || active.current.disabled) return;
    const controller = new AbortController();
    request.current = controller;
    setPending(true);
    try {
      const current = await read(controller.signal);
      const latest = active.current;
      if (!latest || latest.disabled || controller.signal.aborted) return;
      if (
        current.version !== saved.version ||
        current.publishedVersion !== saved.publishedVersion ||
        latest.saved.version !== saved.version ||
        latest.saved.publishedVersion !== saved.publishedVersion ||
        !current.released
      ) {
        setSnapshot(undefined);
        feedback.warning('草稿或正式版已变化，请重新打开资源后核对');
        return;
      }
      apply({ ...current, released: current.released });
    } catch (error) {
      if (!controller.signal.aborted) {
        setSnapshot(undefined);
        feedback.fromError(error, '无法核对已发布版本');
      }
    } finally {
      request.current = null;
      if (!controller.signal.aborted) setPending(false);
    }
  }
  const open =
    snapshot?.version === saved.version && snapshot.publishedVersion === saved.publishedVersion;
  const blocked = disabled || pending;
  return (
    <Flex vertical gap="small">
      <Flex wrap align="center" gap="small">
        <Button
          disabled={blocked}
          onClick={() => (open ? setSnapshot(undefined) : void fetchCurrent(setSnapshot))}
        >
          {open ? '收起版本对比' : '核对已发布版本'}
        </Button>
        {backup && (
          <Button
            disabled={blocked}
            onClick={() =>
              void fetchCurrent((current) => {
                downloadDesignFile(
                  JSON.stringify(backup.content(current.definition), null, 2),
                  backup.name,
                  feedback.warning,
                );
              })
            }
          >
            备份已存草稿
          </Button>
        )}
        {open && restore && (
          <Button
            disabled={blocked}
            onClick={() =>
              void confirm({
                type: 'warning',
                title: '将已发布版本载入编辑区？',
                description:
                  (dirty ? '将替换当前未保存的编辑。' : '') +
                  '已保存的现场草稿在另行保存前保持不变。请先备份需要保留的修改。保存后重新预检，正式版和业务数据保持不变。',
                confirmText: '载入正式版',
                onConfirm: () =>
                  fetchCurrent(({ released }) => {
                    if (active.current?.restore && active.current.dirty === dirty) {
                      active.current.restore(released);
                      setSnapshot(undefined);
                      feedback.success('已载入正式版，请核对后另行保存草稿');
                    }
                  }),
              })
            }
          >
            恢复已发布版本
          </Button>
        )}
        <Typography.Text type="secondary">
          服务器草稿与正式版 V{saved.publishedVersion} 有差异，备份不含浏览器未保存的修改。
        </Typography.Text>
      </Flex>
      {open && snapshot.released && (
        <>
          <Alert
            type="info"
            showIcon
            title="下表比较已存草稿和正式版。现场修改如需保留，请联系来源方合并后续发。"
          />
          <Table
            size="small"
            pagination={{ pageSize: 10, showSizeChanger: false, hideOnSinglePage: true }}
            rowKey="key"
            scroll={{ x: 610, y: 216 }}
            dataSource={draftChanges(snapshot.definition, snapshot.released)}
            columns={[
              { title: '变更项', dataIndex: 'name', width: 130 },
              { title: '已存草稿', dataIndex: 'draft' },
              { title: '本地正式版', dataIndex: 'released' },
            ]}
          />
        </>
      )}
    </Flex>
  );
}
