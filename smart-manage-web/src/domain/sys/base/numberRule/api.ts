import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  NumberRuleListForm,
  NumberRuleSaveForm,
  NumberRuleVO,
  NumberRuleTarget,
  NumberRuleDefaultTarget,
  NumberRuleUsage,
  NumberReference,
  NumberRuleSegment,
  NumberResetPeriod,
} from './types';

export const numberRuleApi = {
  listPage: (form: NumberRuleListForm) =>
    request
      .post<Result<PageData<NumberRuleVO>>>('/sys/base/number-rule/listPage', form)
      .then((response) => response.data.data),
  detail: (id: string) =>
    request
      .post<Result<NumberRuleVO>>('/sys/base/number-rule/detail', { id })
      .then((response) => response.data.data),
  save: (form: NumberRuleSaveForm) =>
    request
      .post<Result<string>>('/sys/base/number-rule/save', form)
      .then((response) => response.data.data),
  delete: (id: string, version: number) =>
    request
      .post<Result<string>>('/sys/base/number-rule/delete', { id, version })
      .then((response) => response.data.data),
  usage: (id: string) =>
    request
      .post<Result<NumberRuleUsage>>('/sys/base/number-rule/usage', { id })
      .then((response) => response.data.data),
  setEnabled: (items: NumberRuleTarget[], enabled: boolean) =>
    request
      .post<Result<string>>(
        enabled ? '/sys/base/number-rule/enable' : '/sys/base/number-rule/disable',
        {
          items,
        },
      )
      .then((response) => response.data.data),
  setDefault: (target: NumberRuleDefaultTarget) =>
    request
      .post<Result<string>>('/sys/base/number-rule/setDefault', target)
      .then((response) => response.data.data),
  references: () =>
    request
      .get<Result<NumberReference[]>>('/sys/base/number-rule/references')
      .then((response) => response.data.data),
  preview: (
    referenceKey: string,
    resetPeriod: NumberResetPeriod,
    segments: NumberRuleSegment[],
    sequenceValue: number,
  ) =>
    request
      .post<Result<string>>('/sys/base/number-rule/preview', {
        referenceKey,
        resetPeriod,
        segments,
        sequenceValue,
      })
      .then((response) => response.data.data),
};
