import { Alert, Button, Flex, Table } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import type { BillObjectDetail } from '../billObject/types';
import { controlsQuantity } from './mappingModel';
import { designFor, schemaChanges, type Design } from './ruleVersion';

interface Props {
  design: Design;
  source: BillObjectDetail;
  target: BillObjectDetail;
  onConfirm: (next: Design) => void;
  onCancel: () => void;
}

export default function RebindModal({ design, source, target, onConfirm, onCancel }: Props) {
  const next = designFor(source, target, design.rule);
  const removed = design.rule.mappings.length - next.rule.mappings.length;
  const removedControls =
    design.rule.entries.filter(controlsQuantity).length -
    next.rule.entries.filter(controlsQuantity).length;
  const rows = [
    ...schemaChanges('源单据', design.source, source),
    ...schemaChanges('目标单据', design.target, target),
  ];
  return (
    <AppModal
      open
      title="确认更新对象版本"
      width={960}
      onCancel={onCancel}
      footer={
        <>
          <Button onClick={onCancel}>取消</Button>
          <Button type="primary" onClick={() => onConfirm(next)}>
            更新并校验
          </Button>
        </>
      }
    >
      <Flex gap="middle" vertical className="sm-conversion-dialog-content">
        <Flex gap="large" wrap>
          <span>
            源单据　{source.name}　V{design.source.version} → V{source.version}
          </span>
          <span>
            目标单据　{target.name}　V{design.target.version} → V{target.version}
          </span>
        </Flex>
        <Alert
          showIcon
          type={removed || removedControls ? 'warning' : 'info'}
          title={
            (removed ? '将清除已移除目标字段的 ' + removed + ' 条映射。' : '') +
            (removedControls ? '将清除已移除目标分录的 ' + removedControls + ' 项数量控制。' : '') +
            '保留标识相同的配置，新增分录默认不生成行。' +
            (next.rule.entries.some(controlsQuantity)
              ? '请在实体关联核对分次下推的数量映射。'
              : '') +
            (design.rule.writebacks?.length ? '失效的反写字段会保留原标识，请重新选择。' : '') +
            '更新后需保存并重新发布。'
          }
        />
        <Table
          size="small"
          rowKey="key"
          pagination={false}
          dataSource={rows}
          locale={{ emptyText: '字段结构未变化，请确认采用新版本' }}
          columns={[
            { title: '对象', dataIndex: 'side', width: 90, ellipsis: true },
            { title: '实体或字段标识', dataIndex: 'field', width: 170, ellipsis: true },
            { title: '原版本', dataIndex: 'before', ellipsis: true },
            { title: '新版本', dataIndex: 'after', ellipsis: true },
          ]}
        />
      </Flex>
    </AppModal>
  );
}
