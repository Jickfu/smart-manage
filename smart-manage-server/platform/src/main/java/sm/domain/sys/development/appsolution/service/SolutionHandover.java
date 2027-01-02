package sm.domain.sys.development.appsolution.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import sm.domain.sys.development.appsolution.model.vo.SolutionDownloadVO;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Member;

import static sm.domain.sys.development.appsolution.service.SolutionPackage.BILL;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.FLOW;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.HOME;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.PRINT;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.REPORT;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.RULE;

/** 只读已校验的制品。现场是否满足要求由接收人核对，不回查来源环境的新版本或配置。 */
final class SolutionHandover {
    // 安装时会校验所有绑定的处理器与参数，停用只影响运行。
    private static final String DISABLED = "（已停用，仍须登记，无需为此启用或授权）";

    private SolutionHandover() {
    }

    static SolutionDownloadVO describe(SolutionPackage bundle) {
        var manifest = bundle.manifest();
        List<String> lines = new ArrayList<>();
        lines.add("应用方案交接说明 · " + manifest.name() + " " + manifest.release());
        lines.add("应用 " + manifest.application() + "　方案 " + manifest.number() + "　包格式 " + manifest.formatVersion());
        lines.add("来源标识 " + manifest.lineage());
        lines.add("原始 ZIP 的 SHA-256 " + bundle.digest());
        lines.add("请单独核实交付来源。摘要只用于核对原始文件内容。");
        lines.add("发布说明（来源填写） " + (manifest.description().isBlank() ? "无" : manifest.description()));
        lines.add("");
        lines.add("随包交付的正式定义（" + manifest.members().size() + " 项，版本号均属来源环境）");
        var requirements = new TreeSet<String>();
        var designs = Set.copyOf(manifest.selection().bills());
        for (var member : manifest.members()) {
            lines.add(label(member) + "　" + member.name() + "　" + member.key() + "　V" + member.version() + "　格式 " + member.schemaVersion());
            details(bundle, member, designs, lines, requirements);
        }
        var directory = manifest.directory();
        if (directory == null) {
            lines.add("不携带应用目录和首页，请核对目标应用、现有菜单和业务入口。");
        } else {
            lines.add("携带应用目录「" + directory.application().name() + "」，菜单共 " + directory.menus().size() + " 项。请核对合并结果及上线状态。");
            var pages = manifest.selection().pages();
            for (var menu : directory.menus()) {
                if (!menu.group() && !pages.contains(menu.objectKey())) {
                    requirements.add("菜单 " + menu.number() + " · 目标环境提供 " + menu.objectKey() + " 及入口权限 " + menu.permission());
                }
            }
        }
        lines.add("");
        lines.add("需由目标环境提供或核对的依赖");
        if (requirements.isEmpty()) {
            lines.add("清单未列出额外提供方，仍须在目标环境预检。");
        } else {
            lines.addAll(requirements);
        }
        lines.add("");
        lines.add("现场准备与验收");
        lines.add("请使用原始 ZIP 导入并预检。逐项检查目标版本、结构变更、占用和现场草稿，排除阻断后重新预检。");
        lines.add("程序、插件实现、用户、任职、岗位授权、个人设置、业务数据、附件内容和编辑草稿均不随包交付。");
        if (manifest.hasFlows()) {
            lines.add("装配工作流，映射审批人员与角色，核对任职、组织覆盖和服务授权后提交核准。");
        }
        lines.add("核对执行记录后配置菜单、操作、字段权限和数据范围。检查编号规则，按引用顺序初始化资料记录。");
        if (!manifest.ofKind(RULE).isEmpty()) {
            lines.add("用实际岗位验证上下游单据、下推权限、数量和关联关系。");
        }
        if (!manifest.ofKind(REPORT).isEmpty()) {
            lines.add("核对报表查询、数据范围、钻取与导出授权，按相同组织和时间对账。");
        }
        if (!manifest.ofKind(PRINT).isEmpty()) {
            lines.add("核对模板启用、打印权限和各实例字体，实测中文、分页及条码或二维码。");
        }
        if (!manifest.ofKind(PRINT).isEmpty() || !manifest.ofKind(REPORT).isEmpty()) {
            lines.add("核对文件中心存储和清理，按岗位生成并领取输出文件。");
        }
        lines.add("响应中断时按原请求号查执行记录。确认失败后修正原因并重新预检。已安装版本需要修正时由来源续发更高版本。");
        // 名称和发布说明由制作者填写。换行仅由固定模板控制，避免说明中的换行冒充现场检查结论。
        var text = String.join("\r\n", lines.stream().map(line -> line.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ")).toList());
        return new SolutionDownloadVO(manifest.number() + "-" + manifest.release() + "-handover.txt", text.getBytes(StandardCharsets.UTF_8));
    }

    private static String label(Member member) {
        return switch (member.kind()) {
            case BILL -> "MASTER_DATA".equals(member.objectKind()) ? "基础资料" : "单据";
            case RULE -> "转换规则";
            case REPORT -> "报表";
            case PRINT -> "打印模板";
            case HOME -> "首页";
            case FLOW -> "审批流程";
            default -> throw new IllegalArgumentException("无效的方案成员类型");
        };
    }

    private static void details(SolutionPackage bundle, Member member, Set<String> designs, List<String> lines, Set<String> requirements) {
        var key = member.key();
        if (BILL.equals(member.kind())) {
            member.referenceSources().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                if (designs.contains(entry.getKey())) {
                    lines.add("  引用包内定义 " + entry.getKey());
                } else {
                    requirements.add(key + " · 引用 " + entry.getKey() + "，提供方和范围 " + entry.getValue() + "，在目标环境核对实际版本和引用权限");
                }
            });
            var body = bundle.definition(member);
            if ("LOCAL".equals(body.path("numbering").path("source").asString(""))) {
                requirements.add(key + " · 现场绑定编号规则");
            }
            if (body.path("workflowEnabled").asBoolean(false)) {
                lines.add("  提交须审批，请核对适用组织和审批方案");
            }
            if (body.hasNonNull("attachments")) {
                requirements.add(key + " · 核对附件存储和访问权限");
            }
            for (var command : body.path("commands")) {
                if ("custom".equals(command.path("operation").asString(""))) {
                    boolean enabled = command.path("enabled").asBoolean(false);
                    String action = key + " · 操作 " + command.path("id").asString("");
                    String note = enabled ? "" : DISABLED;
                    requirements.add(action + (enabled ? " · 授权并核对处理器 " : " · 核对处理器 ") + command.path("handler").asString("") + note);
                    for (var step : command.path("steps")) {
                        requirements.add(action + " · 服务步骤 " + step.path("id").asString("") + " · " + step.path("handler").asString("") + note);
                    }
                }
            }
        }
        if (BILL.equals(member.kind()) || RULE.equals(member.kind())) {
            for (var plugin : bundle.definition(member).path("plugins")) {
                String note = plugin.path("enabled").asBoolean(false) ? "" : DISABLED;
                requirements.add(key + " · 核对插件 " + plugin.path("key").asString("") + note);
            }
        }
        if (RULE.equals(member.kind())) {
            var rule = bundle.rule(member).item();
            lines.add("  " + rule.sourceKey() + " V" + rule.sourceVersion() + " → " + rule.targetKey() + " V" + rule.targetVersion());
            if (rule.codeKey() != null) {
                int version = rule.codeKey().equals(rule.sourceKey()) ? rule.sourceVersion() : rule.targetVersion();
                requirements.add(key + " · 代码单据 " + rule.codeKey() + " V" + version + " · 转换能力 " + member.referenceSources().get(rule.codeKey()));
            }
        }
        if (REPORT.equals(member.kind())) {
            var report = bundle.reports().get(key);
            String source = report.objectKey() + " V" + report.sourceVersion();
            boolean chain = report.lines() != null && report.lines().chain();
            lines.add("  来源 " + source + (chain ? " · 计量规则 " + report.lines().ruleNumber() : ""));
            if (member.referenceSources().containsKey(report.objectKey())) {
                requirements.add(key + " · 代码单据 " + source + " · 批量报表投影" + (chain ? "及计量读取" : ""));
            }
        }
        if (PRINT.equals(member.kind())) {
            var template = bundle.prints().get(key);
            lines.add("  " + (template.report() ? "报表" : "单据") + "来源 " + template.sourceKey() + " V" + template.sourceVersion() + (template.enabled() ? " · 启用" : " · 停用"));
        }
        if (HOME.equals(member.kind())) {
            bundle.home().cards().forEach(card -> lines.add("  首页卡片 " + card.title() + " · " + card.reportKey()));
        }
    }
}
