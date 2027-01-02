import { useState } from 'react';
import { Button, Flex, Input, Popover, Tag } from 'antd';
import { useUserStore } from '@/stores/user';
import PersonalPlans from '../billRuntime/PersonalPlans';
import type { ReportFilter, ReportResult } from './types';

interface Props {
  result: ReportResult;
  filter: ReportFilter;
  change: (next: ReportFilter) => void;
}
const keys = ['terms', 'status', 'keyword', 'progress', 'startDate', 'endDate'];
export default function ReportFilters({ result, filter, change }: Props) {
  const org = useUserStore((state) => state.userInfo?.currentOrgId);
  const [opened, setOpened] = useState(false);
  const [values, setValues] = useState<Record<string, string>>(filter.terms ?? {});
  const fields =
    result.table?.columns.filter((column) =>
      result.definition.lines?.columns.includes(column.id),
    ) ?? [];
  function allowed(item: ReportFilter) {
    if (
      !item ||
      typeof item !== 'object' ||
      Array.isArray(item) ||
      Object.keys(item).some((key) => !keys.includes(key))
    )
      return false;
    const { startDate, endDate, status, keyword, progress, terms } = item;
    return (
      [startDate, endDate].every(
        (value) => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value),
      ) &&
      (!status || ['A', 'B', 'C'].includes(status)) &&
      (!keyword || (typeof keyword === 'string' && keyword.length <= 120)) &&
      (!progress ||
        (result.definition.lines?.mode === 'PROGRESS' && ['OPEN', 'DONE'].includes(progress))) &&
      (!terms ||
        (typeof terms === 'object' &&
          !Array.isArray(terms) &&
          Object.keys(terms).length <= 8 &&
          Object.entries(terms).every(
            ([id, value]) =>
              fields.some((field) => field.id === id) &&
              typeof value === 'string' &&
              value.length <= 120,
          )))
    );
  }
  const terms = Object.fromEntries(
    Object.entries(values)
      .map(([id, value]) => [id, value.trim()])
      .filter(([, value]) => value),
  );
  const saved = { ...filter, startDate: result.startDate, endDate: result.endDate };
  return (
    <>
      <Popover
        trigger="click"
        placement="bottomLeft"
        open={opened}
        onOpenChange={(next) => {
          setValues(filter.terms ?? {});
          setOpened(next);
        }}
        title="按输出列筛选"
        content={
          <Flex vertical gap="small" className="sm-report-terms">
            {fields.map((column) => (
              <Input
                key={column.id}
                aria-label={column.title + '包含'}
                prefix={column.title}
                value={values[column.id] ?? ''}
                placeholder="包含"
                allowClear
                maxLength={120}
                onChange={(event) => setValues({ ...values, [column.id]: event.target.value })}
              />
            ))}
            <Flex align="center" gap="small" justify="end">
              <Button onClick={() => setValues({})}>清空</Button>
              <Button
                type="primary"
                disabled={Object.keys(terms).length > 8}
                onClick={() => {
                  change({ ...filter, terms: Object.keys(terms).length ? terms : undefined });
                  setOpened(false);
                }}
              >
                应用条件（最多八列）
              </Button>
            </Flex>
          </Flex>
        }
      >
        <Button>按列筛选</Button>
      </Popover>
      {Object.entries(filter.terms ?? {}).map(([id, value]) => (
        <Tag key={id}>
          {fields.find((field) => field.id === id)?.title} 包含 {value}
        </Tag>
      ))}
      {org && (
        <PersonalPlans<ReportFilter>
          prefix="report"
          orgId={org}
          resource={result.definition.reportKey}
          version={result.version}
          filters={saved}
          onLoad={change}
          valid={() => allowed(saved)}
          allowed={allowed}
          disabled={false}
        />
      )}
    </>
  );
}
