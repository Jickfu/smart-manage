import { Input, InputNumber, Select, Switch } from 'antd';
import type { BillAttachmentSpec, BillDefinition } from '../billRuntime/types';
import { acceptsDraftValue } from './designOptions';
import Property from './Property';

interface SettingsProps {
  definition: BillDefinition;
  change: (mutate: (next: BillDefinition) => void, merge?: string) => void;
}

const attachmentDefaults: BillAttachmentSpec = {
  title: '附件',
  collapsed: false,
  requiredOnSubmit: false,
  showUploader: true,
  showTime: true,
  allowRemark: true,
};

const switches = [
  ['requiredOnSubmit', '提交必传'],
  ['collapsed', '默认收起'],
  ['showUploader', '显示上传人'],
  ['showTime', '显示时间'],
  ['allowRemark', '允许备注'],
] as const;

export function AttachmentSettings({ definition, change }: SettingsProps) {
  const spec = definition.attachments;
  return (
    <>
      <Property title="整单附件">
        <Switch
          aria-label="整单附件"
          size="small"
          checked={!!spec}
          onChange={(enabled) =>
            change((next) => {
              next.attachments = enabled ? { ...attachmentDefaults } : undefined;
            })
          }
        />
      </Property>
      {spec && (
        <>
          <Property title="面板标题">
            <Input
              aria-label="附件面板标题"
              value={spec.title}
              maxLength={100}
              onChange={(event) =>
                change((next) => {
                  next.attachments!.title = event.target.value;
                }, 'attachments.title')
              }
            />
          </Property>
          <Property title="件数上限">
            <InputNumber
              aria-label="附件件数上限"
              min={1}
              max={100}
              precision={0}
              placeholder="按系统限制"
              value={spec.maxCount}
              onChange={(count) =>
                change((next) => {
                  next.attachments!.maxCount = count;
                })
              }
            />
          </Property>
          {switches.map(([key, label]) => (
            <Property key={key} title={label}>
              <Switch
                size="small"
                aria-label={label}
                checked={spec[key]}
                disabled={key === 'requiredOnSubmit' && !definition.operations.includes('submit')}
                onChange={(enabled) =>
                  change((next) => {
                    next.attachments![key] = enabled;
                  })
                }
              />
            </Property>
          ))}
        </>
      )}
    </>
  );
}

const actions = [
  { value: 'read', label: '读取' },
  { value: 'save', label: '保存' },
  { value: 'submit', label: '提交' },
  { value: 'delete', label: '删除' },
];

export function DataPolicySettings({ definition, change }: SettingsProps) {
  const fields = definition.entities[0]!.fields;
  const policy = definition.dataPolicy;
  return (
    <>
      <Property title="按角色控制">
        <Select
          mode="multiple"
          aria-label="按角色控制的操作"
          placeholder="选择操作"
          allowClear
          maxTagCount="responsive"
          value={policy?.actions ?? []}
          options={actions.filter(
            ({ value }) => value === 'read' || definition.operations.includes(value),
          )}
          onChange={(selected: string[]) =>
            change((next) => {
              next.dataPolicy = selected.length
                ? { ...next.dataPolicy, actions: selected }
                : undefined;
            })
          }
        />
      </Property>
      {policy && (
        <Property title="本人判定">
          <Select
            aria-label="本人判定"
            value={policy.selfField || ''}
            options={[
              { value: '', label: '创建人' },
              ...fields
                .filter((field) => field.type === 'USER')
                .map((field) => ({ value: field.id, label: field.name })),
            ]}
            onChange={(value) =>
              change((next) => {
                next.dataPolicy!.selfField = value || undefined;
              })
            }
          />
        </Property>
      )}
      <div className="sm-bd-note">
        未选操作仅限当前组织本人创建的单据。
        {policy?.selfField ? '本人字段由系统写入当前用户，保存后不可修改。' : ''}
      </div>
      <Property title="下推保护">
        <Select
          mode="multiple"
          aria-label="下推后只读字段"
          placeholder="选择单头字段"
          allowClear
          maxTagCount="responsive"
          showSearch={{ optionFilterProp: 'label' }}
          options={fields
            .filter(acceptsDraftValue)
            .map((field) => ({ value: field.id, label: field.name }))}
          value={definition.sourceLockedFields ?? []}
          onChange={(ids: string[]) =>
            change((next) => {
              next.sourceLockedFields = ids.length ? ids : undefined;
            })
          }
        />
      </Property>
      <div className="sm-bd-note">仅影响之后下推生成的单据。所选字段在补录时只读。</div>
    </>
  );
}
