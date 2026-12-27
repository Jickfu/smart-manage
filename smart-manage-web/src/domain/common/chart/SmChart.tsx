import { useEffect, useEffectEvent, useRef } from 'react';
import { init } from 'echarts/core';
import type { EChartsCoreOption } from 'echarts/core';
import { theme } from 'antd';
import './echartsRegistry';
import './chart.css';

interface SmChartProps {
  option: EChartsCoreOption;
  ariaLabel: string;
}

/** 统一管理 ECharts 生命周期、主题色与容器尺寸变化。 */
export default function SmChart({ option, ariaLabel }: SmChartProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const { token } = theme.useToken();

  const chartRef = useRef<ReturnType<typeof init> | null>(null);
  const renderOption = useEffectEvent(() => {
    // 完整替换配置，数据系列变少时不能留下旧系列。
    chartRef.current?.setOption(
      { textStyle: { color: token.colorText }, ...option },
      { notMerge: true },
    );
  });

  useEffect(() => {
    renderOption();
  }, [option, token.colorText]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    // 保活的首页挂载时可能被隐藏，首次获得有效尺寸再初始化，展示时读取最新数据。
    const observer = new ResizeObserver(() => {
      if (!container.clientWidth || !container.clientHeight) return;
      if (chartRef.current) chartRef.current.resize();
      else {
        chartRef.current = init(container, undefined, { renderer: 'svg' });
        renderOption();
      }
    });
    observer.observe(container);
    return () => {
      observer.disconnect();
      chartRef.current?.dispose();
      chartRef.current = null;
    };
  }, []);

  return <div ref={containerRef} className="sm-chart" role="img" aria-label={ariaLabel} />;
}
