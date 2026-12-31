import { Button, Divider, Flex, Typography } from 'antd';
import ArrowUpOutlined from '@ant-design/icons/ArrowUpOutlined';
import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import FilterSettings from './FilterSettings';
import ValueControl, { type EditorProps, type ValueControlProps } from './ValueControl';
import type { FieldSpec } from './mappingModel';

function BranchSettings({ value, onChange, ...props }: EditorProps) {
  const branches = value.branches ?? [];
  const setBranches = (next: typeof branches) => onChange({ ...value, branches: next });
  const child = { ...props, level: 'branch' as const };
  return (
    <Flex vertical gap={8} className="sm-conversion-dialog-content">
      <Typography.Text type="secondary">
        按顺序取首个满足条件的分支，均未命中时取“其余情况”。
      </Typography.Text>
      {branches.map((branch, index) => (
        <Flex vertical gap={6} key={index}>
          <Flex justify="space-between" align="center">
            <Typography.Text>分支 {index + 1}</Typography.Text>
            <Flex>
              <Button
                type="link"
                disabled={props.disabled || index === 0}
                icon={<ArrowUpOutlined />}
                onClick={() => {
                  const next = [...branches];
                  next.splice(index, 1);
                  next.splice(index - 1, 0, branch);
                  setBranches(next);
                }}
              >
                上移
              </Button>
              <Button
                type="link"
                danger
                icon={<DeleteOutlined />}
                disabled={props.disabled}
                onClick={() => setBranches(branches.filter((_, position) => position !== index))}
              >
                移除
              </Button>
            </Flex>
          </Flex>
          <FilterSettings
            required
            rows={props.rows}
            value={branch.condition}
            disabled={props.disabled}
            onChange={(condition) =>
              setBranches(
                branches.map((item, position) =>
                  index === position
                    ? { ...branch, condition: condition ?? { logic: 'ALL', conditions: [] } }
                    : item,
                ),
              )
            }
          />
          <ValueControl
            {...child}
            value={branch.value}
            onChange={(next) =>
              setBranches(
                branches.map((item, position) =>
                  index === position ? { ...branch, value: next } : item,
                ),
              )
            }
          />
          <Divider size="small" />
        </Flex>
      ))}
      <Button
        type="dashed"
        disabled={props.disabled || branches.length >= 20}
        icon={<PlusOutlined />}
        onClick={() =>
          setBranches([
            ...branches,
            { condition: { logic: 'ALL', conditions: [] }, value: { kind: 'FIELD' } },
          ])
        }
      >
        添加分支
      </Button>
      <Typography.Text>其余情况</Typography.Text>
      <ValueControl
        {...child}
        value={value.otherwise}
        onChange={(otherwise) => onChange({ ...value, otherwise })}
      />
    </Flex>
  );
}

export default function ValueEditor(props: ValueControlProps & { spec: FieldSpec }) {
  return <ValueControl {...props} branchEditor={BranchSettings} />;
}
