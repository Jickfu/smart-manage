import { useMemo } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { orgApi } from '../api';
import { orgQueryKeys } from '../queryKeys';
import type { OrgOptionVO } from '../types';
import { queryOrgOptions } from './queryOrgOptions';

/** 业务引用只允许选择有效组织，历史值按表单已保存的名称回显。 */
export function useAvailableOrgRefSelector(modalTitle: string) {
  const queryClient = useQueryClient();
  return useMemo(
    () =>
      defineRefSelector<OrgOptionVO>({
        selectorKey: ['sys-base-org-available'],
        modalTitle,
        fetchFn: async (params) =>
          queryOrgOptions(
            await queryClient.fetchQuery({
              queryKey: orgQueryKeys.options(),
              queryFn: orgApi.options,
              staleTime: 30_000,
              meta: { errorPresentation: 'local' },
            }),
            params,
          ),
        displayRender: (record) => record.name,
        fieldNames: { key: 'id', label: 'name' },
        columns: [
          { title: '编码', dataIndex: 'number', width: 160 },
          { title: '名称', dataIndex: 'name', width: 180 },
          { title: '长名称', dataIndex: 'namePath' },
        ],
      }),
    [modalTitle, queryClient],
  );
}
