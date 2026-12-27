import { Progress } from 'antd';

interface HomeRatioProps {
  label: string;
  count: number;
  total: number;
}

/** 无可统计对象时不计算比率，满额时仍展示百分比，便于和其他指标对照。 */
export default function HomeRatio({ label, count, total }: HomeRatioProps) {
  if (!total) return <strong className="sm-app-home-metric-value">—</strong>;
  const percent = Number(((count / total) * 100).toFixed(2));
  return (
    <Progress
      type="circle"
      aria-label={label}
      size={76}
      percent={percent}
      status="normal"
      format={() => `${percent}%`}
    />
  );
}
