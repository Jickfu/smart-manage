import { Empty, theme } from 'antd';
import SmChart from '@/domain/common/chart/SmChart';
import { displayTotal, reportGroupName, totalLabel } from './reportDisplay';
import type { ReportDefinition, ReportGroup } from './types';

export default function ReportChart({
  definition,
  groups,
}: {
  definition: ReportDefinition;
  groups: ReportGroup[];
}) {
  const { token } = theme.useToken();
  const valued = !!definition.fieldId;
  const metric = valued ? totalLabel(definition) : definition.lines ? '明细行数' : '单据数';
  const labels = groups.map(({ key }) => reportGroupName(definition, key));
  if (!groups.length || (valued && groups.every((item) => item.total == null)))
    return <Empty description="暂无可统计数据" />;
  // 图形只表示量级，提示和表格始终显示服务端返回的十进制原文。
  const values = groups.map((item) => (valued ? (item.total ?? null) : item.count));
  return (
    <SmChart
      ariaLabel={definition.name + ' · ' + metric}
      option={{
        grid: {
          left: 8,
          right: 18,
          bottom: 10,
          top: 34,
          outerBoundsMode: 'same',
          outerBoundsContain: 'axisLabel',
        },
        xAxis: { type: 'category', data: labels, axisLabel: { hideOverlap: true } },
        yAxis: {
          type: 'value',
          name: metric,
          nameLocation: 'end',
          nameTextStyle: { align: 'left' },
          minInterval: valued ? undefined : 1,
          splitLine: { lineStyle: { color: token.colorSplit } },
        },
        tooltip: {
          trigger: 'item',
          renderMode: 'richText',
          confine: true,
          formatter: ({ dataIndex }: { dataIndex: number }) =>
            labels[dataIndex] + ' · ' + displayTotal(values[dataIndex]?.toString()),
        },
        series: [
          {
            name: metric,
            type: 'bar',
            data: values,
            barMaxWidth: 42,
            itemStyle: { color: token.colorPrimary },
          },
        ],
      }}
    />
  );
}
