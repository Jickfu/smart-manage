import { Descriptions } from 'antd';

/** 只列出需要在目标环境落实的工作，来源端的清单不能证明现场配置已通过。 */
export function Preparation({
  items,
  directory,
}: {
  items: readonly { kind: string; objectKind?: string | null }[];
  directory: boolean;
}) {
  const kinds = new Set(items.map((item) => item.kind));
  const needs: [string, string][] = [
    [
      '应用与入口',
      directory
        ? '核对目录合并结果、菜单落点和应用上线状态。'
        : '目录和首页由现场维护，核对目标应用及业务入口。',
    ],
    [
      '组织与授权',
      '核对任职组织、岗位、菜单、操作、字段权限和数据范围。程序、插件和服务处理器由目标环境部署。',
    ],
    [
      '编号与数据',
      '核对编号方式并绑定本地规则。业务数据、附件内容、个人设置和编辑草稿不随包交付。',
    ],
  ];
  if (items.some((item) => item.objectKind === 'MASTER_DATA'))
    needs.push(['基础资料', '按引用顺序建立资料记录，核对分组、组织范围和引用权限。']);
  if (kinds.has('FLOW'))
    needs.push(['审批', '核对流程版本、人员和角色映射、服务授权及适用组织，提交核准。']);
  if (kinds.has('RULE'))
    needs.push(['转换', '核对两端单据及操作权限，用实际岗位验证下推、数量和关联。']);
  if (kinds.has('REPORT'))
    needs.push(['报表', '分别授权查询、查看来源、钻取及导出，核对统计范围和单位。']);
  if (kinds.has('PRINT'))
    needs.push(['打印', '核对来源版本、模板启用、打印权限和各实例字体，实测中文、分页和扫码。']);
  if (kinds.has('REPORT') || kinds.has('PRINT'))
    needs.push(['文件', '检查文件中心存储和过期清理，使用真实岗位生成并领取文件。']);
  return (
    <Descriptions
      size="small"
      column={1}
      items={needs.map(([label, children]) => ({ key: label, label, children }))}
    />
  );
}
