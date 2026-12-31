import { Button, Form, Input, InputNumber, TreeSelect } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { appWorkspaceApi } from './api';
import { groupTree, UNGROUPED } from './groups';
import type { SaveGroup, WorkspaceGroup, WorkspaceResource } from './types';

export type GroupOperation =
  | { type: 'add'; parentId?: string }
  | { type: 'edit'; group: WorkspaceGroup }
  | { type: 'move'; resource: WorkspaceResource };

const titles = { add: '新增分组', edit: '修改分组', move: '移动分组' };

interface GroupDialogProps {
  application: string;
  groups: WorkspaceGroup[];
  operation: GroupOperation;
  close: () => void;
  complete: (groupId: string) => Promise<void>;
}

export default function GroupDialog({
  application,
  groups,
  operation,
  close,
  complete,
}: GroupDialogProps) {
  const [form] = Form.useForm<SaveGroup>();
  const editing = operation.type === 'edit' ? operation.group : undefined;
  const moving = operation.type === 'move' ? operation.resource : undefined;
  const parentId = operation.type === 'add' ? operation.parentId : editing?.parentId;
  const nodes = groupTree(groups, '', editing?.id);
  const command = useCommandMutation({
    mutationFn: async (values: SaveGroup) => {
      if (moving) {
        const groupId = values.parentId === UNGROUPED ? null : values.parentId;
        await appWorkspaceApi.move({
          application,
          kind: moving.kind,
          resourceId: moving.resourceId,
          expectedGroupId: moving.groupId ?? null,
          groupId,
        });
        return groupId ?? UNGROUPED;
      }
      const group = await appWorkspaceApi.saveGroup({
        application,
        id: editing?.id,
        version: editing?.version,
        number: values.number.trim(),
        name: values.name.trim(),
        parentId: values.parentId ?? null,
        seq: values.seq,
      });
      return group.id;
    },
    successMessage: moving ? '移动成功' : '保存成功',
    onSuccess: complete,
  });
  const busy = command.isPending;
  return (
    <AppModal
      open
      title={titles[operation.type]}
      width={460}
      closeDisabled={busy}
      onCancel={close}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            取消
          </Button>
          <Button type="primary" loading={busy} onClick={form.submit}>
            {moving ? '确定' : '保存'}
          </Button>
        </>
      }
    >
      <Form
        form={form}
        className="sm-edit-form sm-app-modal-content"
        variant="underlined"
        labelCol={{ flex: '92px' }}
        disabled={busy}
        initialValues={
          moving ? { parentId: moving.groupId ?? UNGROUPED } : { seq: 10, ...editing, parentId }
        }
        onFinish={(values) => command.mutate(values)}
      >
        <FormFieldGrid maxColumns={1}>
          {moving && (
            <FormFieldCell>
              <Form.Item className="sm-edit-field-content" label="资源名称">
                {moving.name}
              </Form.Item>
            </FormFieldCell>
          )}
          <FormFieldCell>
            <Form.Item
              className="sm-edit-field-content"
              label={moving ? '目标分组' : '上级分组'}
              name="parentId"
              rules={
                moving
                  ? [
                      { required: true, message: '请选择目标分组' },
                      {
                        validator: (_rule, value: string) =>
                          value === (moving.groupId ?? UNGROUPED)
                            ? Promise.reject(new Error('请选择其他分组'))
                            : Promise.resolve(),
                      },
                    ]
                  : undefined
              }
            >
              <TreeSelect
                allowClear={!moving}
                placeholder="顶级分组"
                treeDefaultExpandAll
                showSearch={{ treeNodeFilterProp: 'title' }}
                treeData={
                  moving ? [{ key: UNGROUPED, value: UNGROUPED, title: '未分组' }, ...nodes] : nodes
                }
              />
            </Form.Item>
          </FormFieldCell>
          {!moving && (
            <>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  label="分组编码"
                  name="number"
                  rules={[{ required: true, whitespace: true, message: '请输入分组编码' }]}
                >
                  <Input maxLength={40} />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  label="分组名称"
                  name="name"
                  rules={[{ required: true, whitespace: true, message: '请输入分组名称' }]}
                >
                  <Input maxLength={100} />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  label="排序"
                  name="seq"
                  rules={[{ required: true, message: '请输入排序' }]}
                >
                  <InputNumber min={0} max={2147483647} precision={0} />
                </Form.Item>
              </FormFieldCell>
            </>
          )}
        </FormFieldGrid>
      </Form>
    </AppModal>
  );
}
