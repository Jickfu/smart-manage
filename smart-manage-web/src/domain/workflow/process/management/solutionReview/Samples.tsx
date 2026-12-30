import { useState } from 'react';
import { Alert, Flex, Form, Tabs } from 'antd';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import RefSelector from '@/domain/common/component/RefSelector';
import { useAvailableOrgRefSelector } from '@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { useReviewEditor } from '@/domain/sys/development/appSolution/review/reviewContext';
import { readDetailRows } from '@/domain/sys/development/appSolution/review/trialValues';
import type { Sample } from '@/domain/sys/development/appSolution/review/types';
import { TrialInputs } from '../../design/TrialInputs';
import { trialVariables } from '../../design/model';
import type { BusinessFields } from '../../design/types';

// 目标允许暂存不完整的试算数据。无效的明细不能直接交给试算表格解析，也不能静默改成空明细。
function readable(fields: BusinessFields, sample: Sample) {
  return Object.keys(fields.detailFields ?? {}).every((key) => {
    const value = sample.variables[key];
    return value == null || readDetailRows(value) != null;
  });
}

export function Samples({ fields }: { fields: BusinessFields }) {
  const { settings, review, disabled, change } = useReviewEditor();
  const samples = settings.samples;
  // 试算可能包含多组金额边界和明细。一次只挂载当前样例的输入控件，数据始终保留在宿主表单。
  const [selected, setSelected] = useState<number>();
  const visible = samples.flatMap((sample, index) =>
    sample.business === fields.key ? [index] : [],
  );
  const active = selected != null && visible.includes(selected) ? selected : visible[0];
  const org = useAvailableOrgRefSelector('选择试算组织');
  const applicant = useUserRefSelector({ title: '选择样例申请人' });
  // 组织和人员各自分配主键，确认试算前的临时名称也要分别缓存。
  const [orgNames, setOrgNames] = useState<Record<string, string>>({});
  const [applicantNames, setApplicantNames] = useState<Record<string, string>>({});
  return (
    <Flex vertical gap="small">
      <div className="sm-wf-section">
        <span>为不同组织或金额边界添加样例，点击下方「核对并试算」查看命中的方案。</span>
        <EditSectionActionButton
          disabled={disabled || samples.length >= 100}
          onClick={() => {
            setSelected(samples.length);
            change({
              samples: [
                ...samples,
                { business: fields.key, variables: trialVariables(fields, {}) },
              ],
            });
          }}
        >
          新增样例
        </EditSectionActionButton>
      </div>
      {active != null && (
        <Tabs
          type="card"
          size="small"
          destroyOnHidden
          activeKey={String(active)}
          onChange={(key) => setSelected(Number(key))}
          tabBarExtraContent={
            <EditSectionActionButton
              danger
              disabled={disabled}
              onClick={() => {
                setSelected(undefined);
                change({ samples: samples.filter((_item, position) => position !== active) });
              }}
            >
              移除当前样例
            </EditSectionActionButton>
          }
          items={visible.map((index) => {
            const sample = samples[index]!;
            function update(patch: Partial<Sample>) {
              change({
                samples: samples.map((item, position) =>
                  position === index ? { ...item, ...patch } : item,
                ),
              });
            }
            return {
              key: String(index),
              label: '样例 ' + (index + 1),
              children: !readable(fields, sample) ? (
                <Alert type="error" title="样例的明细格式无效，请移除并重新添加。" showIcon />
              ) : (
                <TrialInputs
                  // 移除当前样例后下一组可能复用同一序号，重建明细以清除前一组的行选择。
                  key={samples.length + ':' + index}
                  maxColumns={4}
                  business={fields}
                  samples={sample.variables}
                  disabled={disabled}
                  onChange={(variables) => update({ variables: trialVariables(fields, variables) })}
                >
                  <FormFieldCell>
                    <Form.Item className="sm-edit-field-content" label="单据所属组织" required>
                      <RefSelector
                        {...org}
                        disabled={disabled}
                        placeholder="请选择试算组织"
                        value={
                          sample.orgId
                            ? {
                                id: sample.orgId,
                                name:
                                  review.orgNames[sample.orgId] ??
                                  orgNames[sample.orgId] ??
                                  sample.orgId,
                              }
                            : null
                        }
                        onChange={(record) => {
                          if (Array.isArray(record)) return;
                          if (record)
                            setOrgNames((previous) => ({
                              ...previous,
                              [String(record.id)]: String(record.name),
                            }));
                          update({ orgId: record ? String(record.id) : null, applicantId: null });
                        }}
                      />
                    </Form.Item>
                  </FormFieldCell>
                  <FormFieldCell>
                    <Form.Item className="sm-edit-field-content" label="申请人">
                      <RefSelector
                        {...applicant}
                        disabled={disabled}
                        placeholder="可选择样例申请人"
                        value={
                          sample.applicantId
                            ? {
                                id: sample.applicantId,
                                name:
                                  review.applicantNames[sample.applicantId] ??
                                  applicantNames[sample.applicantId] ??
                                  sample.applicantId,
                              }
                            : null
                        }
                        onChange={(record) => {
                          if (Array.isArray(record)) return;
                          if (record)
                            setApplicantNames((previous) => ({
                              ...previous,
                              [String(record.id)]: String(record.name),
                            }));
                          update({ applicantId: record ? String(record.id) : null });
                        }}
                      />
                    </Form.Item>
                  </FormFieldCell>
                </TrialInputs>
              ),
            };
          })}
        />
      )}
    </Flex>
  );
}
