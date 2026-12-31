import { useState } from 'react';
import { Button, Form, Input, Radio, Select } from 'antd';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import AppModal from '@/domain/common/component/AppModal';
import { newDefinition, tableName, validCode } from './model';
import type {
  BillDefinition,
  BillObjectReference,
  MasterDataSettings,
  ObjectKind,
} from '../billRuntime/types';
import { structures, masterScopes } from '../billRuntime/masterLabels';
import ObjectReferenceSettings from './ObjectReferenceSettings';
import type { DesignCatalog, BillDesignSummary } from './types';

interface NewDesignProps {
  application?: string;
  objectKind?: ObjectKind;
  catalog: DesignCatalog;
  list: BillDesignSummary[];
  onSubmit: (definition: BillDefinition) => void;
  onClose: () => void;
}
export default function NewDesign({
  application,
  objectKind,
  catalog,
  list,
  onSubmit,
  onClose,
}: NewDesignProps) {
  const [appKey, setAppKey] = useState(application);
  const [kind, setKind] = useState<ObjectKind>(objectKind ?? 'BILL');
  const [structure, setStructure] = useState<MasterDataSettings['structure']>('FLAT');
  const [scope, setScope] = useState<MasterDataSettings['scope']>('ORGANIZATION');
  const [group, setGroup] = useState<BillObjectReference | null>(null);
  const master = kind === 'MASTER_DATA';
  const title = master ? '基础资料' : '单据';
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [table, setTable] = useState<string>();
  const [submitted, setSubmitted] = useState(false);
  const domain = appKey?.split('.')[0];
  const generated = domain && code ? tableName(domain, code) : '';
  const validation = {
    app: appKey ? undefined : '请选择所属应用',
    code: !validCode(code)
      ? '以小写字母开头，用单个下划线分隔小写字母和数字，最多 30 位，不可使用保留名'
      : list.some((item) => item.objectKey === appKey + '.' + code)
        ? '该应用下已存在此对象编码'
        : undefined,
    name: name.trim() ? undefined : '请填写' + title + '名称',
    group: master && structure === 'GROUPED' && !group ? '请选择树形基础资料' : undefined,
    table:
      domain &&
      (table ?? generated).length > domain.length + 3 &&
      (table ?? generated).startsWith('t_' + domain + '_') &&
      /^[a-z][a-z0-9_]{0,49}$/.test(table ?? generated)
        ? undefined
        : '使用领域前缀和小写表名，最多 50 位',
  };
  function check(key: keyof typeof validation) {
    return submitted && validation[key]
      ? { validateStatus: 'error' as const, help: validation[key] }
      : {};
  }
  function create() {
    setSubmitted(true);
    if (appKey && !Object.values(validation).some(Boolean))
      onSubmit(
        newDefinition(
          appKey,
          code,
          name.trim(),
          table ?? generated,
          master ? { structure, scope, group } : undefined,
        ),
      );
  }
  return (
    <AppModal
      open
      width={560}
      title={'新建' + title}
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>取消</Button>
          <Button type="primary" onClick={create}>
            开始设计
          </Button>
        </>
      }
    >
      <Form
        className="sm-edit-form sm-bd-create"
        layout="vertical"
        variant="underlined"
        component="div"
      >
        <FormFieldGrid maxColumns={2}>
          {!objectKind && (
            <FormFieldCell fullWidth>
              <Form.Item className="sm-edit-field-content" label="对象类型" required>
                <Radio.Group
                  value={kind}
                  options={[
                    { value: 'BILL', label: '单据' },
                    { value: 'MASTER_DATA', label: '基础资料' },
                  ]}
                  onChange={(event) => setKind(event.target.value)}
                />
              </Form.Item>
            </FormFieldCell>
          )}
          <FormFieldCell fullWidth>
            <Form.Item
              className="sm-edit-field-content"
              label="所属应用"
              required
              {...check('app')}
            >
              <Select
                aria-label="所属应用"
                value={appKey}
                disabled={!!application}
                placeholder="选择领域与应用"
                showSearch={{ optionFilterProp: 'label' }}
                options={catalog.apps.map((app) => ({
                  label: app.name + ' · ' + app.domain + '.' + app.app,
                  value: app.domain + '.' + app.app,
                }))}
                onChange={(value) => {
                  setAppKey(value);
                  setTable(undefined);
                }}
              />
            </Form.Item>
          </FormFieldCell>
          {master && (
            <>
              <FormFieldCell>
                <Form.Item className="sm-edit-field-content" label="资料结构" required>
                  <Select
                    aria-label="资料结构"
                    options={structures}
                    value={structure}
                    onChange={setStructure}
                  />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item className="sm-edit-field-content" label="使用范围" required>
                  <Select
                    aria-label="使用范围"
                    options={masterScopes}
                    value={scope}
                    onChange={(next) => {
                      setScope(next);
                      if (next === 'GLOBAL') setGroup(null);
                    }}
                  />
                </Form.Item>
              </FormFieldCell>
              {structure === 'GROUPED' && (
                <FormFieldCell fullWidth>
                  <Form.Item
                    className="sm-edit-field-content"
                    label="分组资料"
                    required
                    {...check('group')}
                  >
                    <ObjectReferenceSettings
                      ownerKey=""
                      treeOnly
                      globalOnly={scope === 'GLOBAL'}
                      pickerOnly
                      value={group}
                      onChange={setGroup}
                    />
                  </Form.Item>
                </FormFieldCell>
              )}
            </>
          )}
          <FormFieldCell fullWidth>
            <Form.Item
              className="sm-edit-field-content"
              label={title + '名称'}
              required
              {...check('name')}
            >
              <Input
                aria-label={title + '名称'}
                maxLength={100}
                placeholder={master ? '例如 费用承担项目' : '例如 出差申请'}
                value={name}
                onChange={(event) => setName(event.target.value)}
              />
            </Form.Item>
          </FormFieldCell>
          <FormFieldCell fullWidth>
            <Form.Item
              className="sm-edit-field-content"
              label={title + '编码'}
              required
              {...check('code')}
            >
              <Input
                aria-label={title + '编码'}
                maxLength={30}
                placeholder={master ? '例如 project' : '例如 travel'}
                prefix={<span>{appKey && appKey + '.'}</span>}
                value={code}
                onChange={(event) => setCode(event.target.value)}
              />
            </Form.Item>
          </FormFieldCell>
          <FormFieldCell fullWidth>
            <Form.Item
              className="sm-edit-field-content"
              label="主表名"
              required
              {...check('table')}
            >
              <Input
                aria-label="主表名"
                maxLength={50}
                placeholder="随领域和编码生成"
                value={table ?? generated}
                onChange={(event) => setTable(event.target.value || undefined)}
              />
            </Form.Item>
          </FormFieldCell>
        </FormFieldGrid>
      </Form>
    </AppModal>
  );
}
