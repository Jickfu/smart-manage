import { Alert, Button, Card, Flex, Input, Select, Typography } from 'antd';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { applicationHomes } from '@/domain/common/registry/applicationHomes.gen';
import type { HomeCard, HomeLayout, ReportCatalog } from '../../report/types';
import { cardLimit, homeIssue } from './designModel';

interface Props {
  application: string;
  disabled: boolean;
  model: HomeLayout;
  catalog?: ReportCatalog;
  onChange: (definition: HomeLayout) => void;
}

const labels = { COUNT: '单据数', TOTAL: '合计', CHART: '分组图表' };
export default function HomeFields({ application, disabled, model, catalog, onChange }: Props) {
  const { cards } = model;
  const issue = catalog && homeIssue(model, catalog);
  const reports = catalog?.reports ?? [];
  function update(index: number, changes: Partial<HomeCard>) {
    onChange({
      cards: cards.map((card, position) => (index === position ? { ...card, ...changes } : card)),
    });
  }
  function move(index: number, step: number) {
    const next = [...cards];
    next.splice(index + step, 0, ...next.splice(index, 1));
    onChange({ cards: next });
  }
  const available = reports.map((item) => ({
    value: item.reportKey,
    label: item.name + ' · ' + item.reportKey + ' · V' + item.version,
  }));
  return (
    <Flex vertical gap="middle">
      {applicationHomes.some((item) => item.appNumber === application.split('.')[1]) && (
        <Alert
          showIcon
          type="info"
          title="本应用已有专属首页，发布的编排仅在没有专属首页的环境中生效"
        />
      )}
      <Flex align="center" justify="space-between">
        <Typography.Text type="secondary">
          每行四列，卡片按顺序排列。引用报表的最新发布版及默认期间。
        </Typography.Text>
        {!disabled && (
          <EditSectionActionButton
            disabled={cards.length >= cardLimit || !reports.length}
            onClick={() =>
              onChange({ cards: [...cards, { reportKey: '', title: '', kind: 'COUNT', span: 2 }] })
            }
          >
            添加卡片
          </EditSectionActionButton>
        )}
      </Flex>
      {!reports.length && catalog && (
        <Alert showIcon type="info" title="请先发布报表，再添加首页卡片" />
      )}
      <EditableDetailTable
        editable={!disabled}
        dataSource={cards.map((card, index) => ({ ...card, key: index }))}
        locale={{ emptyText: '暂未配置卡片，首页保留快速发起' }}
        scroll={{ x: 901, y: 260 }}
        columns={[
          {
            title: <RequiredDetailColumnTitle>报表</RequiredDetailColumnTitle>,
            width: 238,
            render: (_, card, index) => (
              <Select
                className="sm-edit-control-full"
                size="small"
                aria-label={'第' + (index + 1) + '行报表'}
                disabled={disabled}
                value={card.reportKey || undefined}
                showSearch={{ optionFilterProp: 'label' }}
                options={available}
                popupMatchSelectWidth={365}
                placeholder="选择报表"
                onChange={(reportKey) => {
                  const report = reports.find((item) => item.reportKey === reportKey);
                  if (report)
                    update(index, {
                      reportKey,
                      title: card.title || report.name,
                      kind: card.kind === 'TOTAL' && !report.hasValue ? 'COUNT' : card.kind,
                    });
                }}
              />
            ),
          },
          {
            title: <RequiredDetailColumnTitle>卡片标题</RequiredDetailColumnTitle>,
            width: 208,
            render: (_, card, index) => (
              <Input
                aria-label={'第' + (index + 1) + '行卡片标题'}
                size="small"
                disabled={disabled}
                maxLength={60}
                value={card.title}
                onChange={(event) => update(index, { title: event.target.value })}
              />
            ),
          },
          {
            title: '展示内容',
            width: 132,
            render: (_, card, index) => (
              <Select
                className="sm-edit-control-full"
                size="small"
                aria-label={'第' + (index + 1) + '行展示内容'}
                disabled={disabled}
                value={card.kind}
                options={Object.entries(labels).map(([value, label]) => ({
                  value,
                  label,
                  disabled:
                    value === 'TOTAL' &&
                    !reports.find((item) => item.reportKey === card.reportKey)?.hasValue,
                }))}
                onChange={(kind) => update(index, { kind })}
              />
            ),
          },
          {
            title: '宽度',
            width: 105,
            render: (_, card, index) => (
              <Select
                className="sm-edit-control-full"
                size="small"
                aria-label={'第' + (index + 1) + '行宽度'}
                disabled={disabled}
                options={[1, 2, 3, 4].map((value) => ({ value, label: value + ' 列' }))}
                value={card.span}
                onChange={(span) => update(index, { span })}
              />
            ),
          },
          {
            title: '操作',
            width: 174,
            hidden: disabled,
            fixed: 'end',
            render: (_value, _card, index) => (
              <Flex>
                <Button type="link" size="small" disabled={!index} onClick={() => move(index, -1)}>
                  上移
                </Button>
                <Button
                  type="link"
                  size="small"
                  disabled={index === cards.length - 1}
                  onClick={() => move(index, 1)}
                >
                  下移
                </Button>
                <Button
                  type="link"
                  size="small"
                  danger
                  onClick={() =>
                    onChange({ cards: cards.filter((_, position) => position !== index) })
                  }
                >
                  移除
                </Button>
              </Flex>
            ),
          },
        ]}
      />
      {issue && <Typography.Text type="danger">{issue}</Typography.Text>}
      {!!cards.length && (
        <>
          <Typography.Text>布局预览</Typography.Text>
          <HomeCardGrid>
            {cards.map((card, index) => (
              <Card
                key={index}
                className={'sm-home-card-span-' + card.span}
                size="small"
                title={<HomeCardTitle>{card.title || '未命名卡片'}</HomeCardTitle>}
              >
                {labels[card.kind]}　
                {reports.find((item) => item.reportKey === card.reportKey)?.name ?? card.reportKey}
              </Card>
            ))}
          </HomeCardGrid>
        </>
      )}
    </Flex>
  );
}
