import { useState } from 'react';
import { Alert, Button, Form } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import RefSelector from '@/domain/common/component/RefSelector';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useAvailableOrgRefSelector } from '@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector';
import { designApi } from '../design/api';
import { designKeys } from '../design/queryKeys';
import { FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import BusinessSelector from '../design/BusinessSelector';
import { TrialInputs } from '../design/TrialInputs';
import { trialVariables } from '../design/model';
import { managementApi } from './api';
import { managementKeys } from './queryKeys';
import type { Binding } from './types';
import '../design/flow.css';

interface Props {
  selected?: Binding;
  onClose: () => void;
}
export function MatchSimulation({ selected, onClose }: Props) {
  const currentOrg = useUserStore((state) => state.userInfo?.currentOrgId);
  const currentOrgName = useUserStore((state) => state.userInfo?.currentOrgName);
  const administrator = useUserStore(selectIsAdministrator);
  const selector = useAvailableOrgRefSelector('选择单据所属组织');
  const [org, setOrg] = useState<Record<string, unknown> | null>(() =>
    administrator && selected?.orgId
      ? { id: selected.orgId, name: selected.orgName }
      : currentOrg
        ? { id: currentOrg, name: currentOrgName ?? currentOrg }
        : null,
  );
  const [businessType, setBusinessType] = useState(selected?.businessType);
  const [samples, setSamples] = useState<Record<string, string>>({});
  const businesses = useQuery({
    queryKey: designKeys.businesses,
    queryFn: designApi.businesses,
    meta: { errorPresentation: 'local-initial' },
  });
  const visibleBusiness = businesses.data?.find((item) => item.key === businessType);
  // 只有按选中方案预填且可见目录查不到该业务时，才按方案详情权限获取原绑定。
  const needsBinding = Boolean(
    selected && businessType === selected.businessType && businesses.isSuccess && !visibleBusiness,
  );
  const bindingDetail = useQuery({
    queryKey: managementKeys.detail(selected?.id),
    queryFn: () => managementApi.detail(selected!.id),
    enabled: needsBinding,
    meta: { errorPresentation: 'local-initial' },
  });
  const bindingError = needsBinding ? getBlockingQueryError(bindingDetail) : null;
  const error = getBlockingQueryError(businesses) ?? bindingError;
  const bound = needsBinding ? (bindingDetail.data?.boundBusiness ?? undefined) : undefined;
  const business = error
    ? undefined
    : (visibleBusiness ?? (bound?.key === businessType ? bound : undefined));
  const simulation = useCommandMutation({
    mutationFn: managementApi.simulate,
    gcTime: 0,
    retry: false,
  });
  const result = simulation.data;
  const binding = result?.binding;
  function changeBusiness(next: string) {
    if (next === businessType) return;
    simulation.reset();
    setBusinessType(next);
    setSamples({});
  }
  return (
    <AppModal
      title="模拟匹配"
      open
      width={640}
      bodyMode="fixed"
      closeDisabled={simulation.isPending}
      onCancel={onClose}
      footer={
        <>
          <Button disabled={simulation.isPending} onClick={onClose}>
            关闭
          </Button>
          <Button
            type="primary"
            disabled={!business || !org?.id}
            loading={simulation.isPending}
            onClick={() => {
              if (business && org?.id)
                simulation.mutate({
                  businessType: business.key,
                  orgId: String(org.id),
                  variables: trialVariables(business, samples),
                });
            }}
          >
            检查匹配
          </Button>
        </>
      }
    >
      <div className="sm-wf-dialog sm-wf-fields">
        {error ? (
          <RequestErrorState
            error={error}
            onRetry={() => void (bindingError ? bindingDetail : businesses).refetch()}
          />
        ) : (
          <>
            {result ? (
              <Alert
                type={result.matched ? 'success' : 'warning'}
                showIcon
                title={result.matched ? '已匹配流程方案' : '未选出唯一方案'}
                description={
                  <div>
                    <p>{result.reason}</p>
                    {binding && (
                      <p>
                        {binding.name} · {binding.definitionName} V{binding.publishedVersion} ·
                        优先级 {binding.priority}
                      </p>
                    )}
                  </div>
                }
              />
            ) : (
              <p className="sm-wf-hint">
                按单据所属组织和样例数据检查已启用的流程方案，不会提交单据或启动流程。
              </p>
            )}
            <TrialInputs
              business={business}
              samples={samples}
              disabled={simulation.isPending}
              onChange={(next) => {
                simulation.reset();
                setSamples(next);
              }}
            >
              <FormFieldCell>
                <Form.Item className="sm-edit-field-content" label="业务单据" required>
                  {needsBinding && business ? (
                    <span className="sm-edit-readonly">
                      {business.name}
                      {business.directoryHidden && '（目录已隐藏）'}
                      <Button
                        type="link"
                        size="small"
                        disabled={simulation.isPending}
                        onClick={() => changeBusiness('')}
                      >
                        改选单据
                      </Button>
                    </span>
                  ) : (
                    <BusinessSelector
                      businesses={businesses.data ?? []}
                      value={businessType}
                      disabled={
                        simulation.isPending || businesses.isLoading || bindingDetail.isLoading
                      }
                      onChange={changeBusiness}
                    />
                  )}
                </Form.Item>
                {needsBinding && bindingDetail.isSuccess && !business && (
                  <span className="sm-wf-hint">原方案绑定的业务已不可用，请重新选择单据。</span>
                )}
              </FormFieldCell>
              <FormFieldCell>
                <Form.Item className="sm-edit-field-content" label="单据所属组织" required>
                  <RefSelector
                    {...selector}
                    placeholder="请选择单据所属组织"
                    value={org}
                    disabled={!administrator || simulation.isPending}
                    onChange={(record) => {
                      simulation.reset();
                      setOrg(Array.isArray(record) ? null : record);
                    }}
                  />
                </Form.Item>
              </FormFieldCell>
            </TrialInputs>
          </>
        )}
      </div>
    </AppModal>
  );
}
