import { useState } from 'react';
import { Alert, Button, Form } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { menuFields, menuValues, type MenuSelection } from '../../base/menu/menuFields';
import type { MenuCompilation, MenuItem } from './menuCompilation';
import type { WorkspaceApplication } from './types';

export interface MenuEditor {
  item?: MenuItem;
  level: number;
  parentNumber?: string | null;
  featureId?: string;
  component?: string;
  title?: string;
}

interface Props {
  current: WorkspaceApplication;
  compilation: MenuCompilation;
  items: MenuItem[];
  editor: MenuEditor;
  save: (item: MenuItem) => void;
  close: () => void;
}

const installedBindings = new Set([
  'feature',
  'permission',
  'targetType',
  'component',
  'path',
  'externalUrl',
  'externalOpenMode',
]);

/** 目录中尚未落库的分组只能按稳定编码选择，页面与权限联动沿用基础设置。 */
export default function WorkspaceMenuDialog({
  current,
  compilation,
  items,
  editor,
  save,
  close,
}: Props) {
  const app = { id: current.id, name: current.appName, number: current.app };
  const [form] = Form.useForm();
  const original = editor.item?.menu;
  const create = !original;
  const installed = !!original?.id && compilation.installedMenuIds.includes(original.id);
  const feature = compilation.features.find(
    (row) => row.id === (original?.featureId ?? editor.featureId),
  );
  const permission = compilation.permissions.find((row) => row.id === original?.permissionId);
  const [selection, setSelection] = useState<MenuSelection>({
    app,
    level: editor.level,
    feature,
    targetType: original?.targetType ?? (editor.level === 1 ? 'INTERNAL_PAGE' : undefined),
    component: original?.component ?? editor.component,
  });
  const definition = menuFields(create, original?.id, selection, setSelection);
  const fields: EditField[] = definition.fields.map((field) => {
    if (
      field.dataIndex === 'app' ||
      field.dataIndex === 'level' ||
      (installed && installedBindings.has(field.dataIndex))
    )
      return { ...field, disabled: true };
    if (field.dataIndex === 'parent')
      return {
        label: '所属分组',
        dataIndex: 'parentNumber',
        type: 'select',
        options: [
          { label: '应用根级', value: '' },
          ...items
            .filter((row) => row.menu.level === 0)
            .map((row) => ({ label: row.menu.name, value: row.menu.number })),
        ],
      };
    return field;
  });
  fields.push({ label: '启用入口', dataIndex: 'enabled', type: 'switch' });
  const initial = {
    sort: 99,
    name: editor.title,
    component: editor.component,
    path: editor.component ? '/' + editor.component : undefined,
    targetType: selection.targetType,
    ...original,
    app,
    feature,
    permission,
    level: editor.level,
    parentNumber: editor.item?.parentNumber ?? editor.parentNumber ?? '',
    enabled: editor.item?.enabled ?? true,
  };
  function submit(values: Record<string, unknown>) {
    const menu = menuValues(values);
    const number = menu.number!;
    if (create && items.some((row) => row.menu.number === number)) {
      form.setFields([{ name: 'number', errors: ['当前应用已有此菜单编码'] }]);
      return;
    }
    save({
      menu: { ...menu, number, id: original?.id, version: original?.version },
      parentNumber: (values.parentNumber as string) || null,
      enabled: !!values.enabled,
    });
  }
  return (
    <AppModal
      open
      title={create ? (editor.level === 0 ? '新建菜单分组' : '添加页面') : '编辑菜单'}
      bodyMode="fixed"
      width={820}
      onCancel={close}
      footer={
        <>
          <Button onClick={close}>取消</Button>
          <Button type="primary" onClick={form.submit}>
            确定
          </Button>
        </>
      }
    >
      <div className="sm-app-modal-content">
        {installed && (
          <Alert
            type="info"
            showIcon
            title="此入口由应用方案安装，功能、目标和权限由方案管理。可调整显示、位置和启用状态。"
          />
        )}
        {!installed &&
          editor.level === 0 &&
          !compilation.permissions.some((item) => item.appLevel) && (
            <Alert
              type="info"
              showIcon
              title="当前应用没有应用级权限。请先在基础设置的权限管理中新增应用级权限，也可以直接添加根级页面。"
            />
          )}
        {definition.targetProblem && (
          <Alert type="warning" showIcon title={definition.targetProblem} />
        )}
        <Form
          form={form}
          className="sm-edit-form"
          layout="vertical"
          variant="underlined"
          initialValues={initial}
          onFinish={submit}
          onValuesChange={(changed) => definition.onValuesChange(changed, form)}
        >
          <EditFormFields fields={fields} maxColumns={2} />
        </Form>
      </div>
    </AppModal>
  );
}
