import { useState, type Key } from 'react';
import { Button, Flex, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import type { BillObjectField } from '../billObject/types';
import { selectedRow, suggested, type SourceRow, typeNames } from './mappingModel';
import type { Mapping } from './types';

interface Props {
  rows: SourceRow[];
  scope: string;
  fields: BillObjectField[];
  entryId?: string;
  mappings: Mapping[];
  last: Mapping[];
  disabled: boolean;
  onChange: (items: Mapping[], added: Mapping[]) => void;
}
export default function SuggestMappings({
  rows,
  scope,
  fields,
  entryId,
  mappings,
  last,
  disabled,
  onChange,
}: Props) {
  const suggestions = suggested(rows, scope, fields, mappings, entryId);
  const [selection, setSelection] = useState<Key[]>();
  // 仅撤销仍保持原样的建议，用户后来改过的行保留。
  const undo = last.filter((item) => mappings.includes(item));
  return (
    <>
      <Button
        disabled={disabled || !suggestions.length}
        onClick={() => setSelection(suggestions.map((item) => item.target.fieldId))}
      >
        自动匹配（{suggestions.length}）
      </Button>
      {!!undo.length && (
        <Button
          type="link"
          disabled={disabled}
          onClick={() => {
            onChange(
              mappings.filter((item) => !undo.includes(item)),
              [],
            );
          }}
        >
          撤销本次匹配
        </Button>
      )}
      {selection && (
        <AppModal
          open
          title="预览自动匹配"
          width={760}
          onCancel={() => setSelection(undefined)}
          footer={
            <>
              <Button onClick={() => setSelection(undefined)}>取消</Button>
              <Button
                type="primary"
                disabled={disabled || !selection.length}
                onClick={() => {
                  const added = suggestions.filter((item) =>
                    selection.includes(item.target.fieldId),
                  );
                  onChange([...mappings, ...added], added);
                  setSelection(undefined);
                }}
              >
                应用所选（{selection.length}）
              </Button>
            </>
          }
        >
          <Flex vertical gap={12} className="sm-conversion-dialog-content">
            <Typography.Text type="secondary">
              只列出当前实体中标识和类型一致的未配置字段，保留已有设置。
            </Typography.Text>
            <EditableDetailTable
              editable={!disabled}
              selectedRowKeys={selection}
              onSelectedRowKeysChange={setSelection}
              rowKey={(item) => item.target.fieldId}
              dataSource={suggestions}
              columns={[
                {
                  title: '目标字段',
                  render: (_, item) =>
                    fields.find((field) => field.id === item.target.fieldId)?.name,
                },
                { title: '来源字段', render: (_, item) => selectedRow(rows, item.value)?.path },
                { title: '标识', render: (_, item) => selectedRow(rows, item.value)?.code },
                {
                  title: '类型',
                  render: (_, item) => typeNames[selectedRow(rows, item.value)?.type ?? ''],
                },
              ]}
            />
          </Flex>
        </AppModal>
      )}
    </>
  );
}
