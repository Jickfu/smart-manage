package sm.domain.sys.development.appworkspace.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Choice;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billprint.service.PrintReadinessService;
import sm.domain.sys.development.billprint.service.PrintReadinessService.Template;
import sm.system.exception.BizException;

/** 只在所选输出任务中核对环境。普通办单和 Excel 导出均不依赖 PDF 字体。 */
@Component
@RequiredArgsConstructor
class WorkspaceOutputReadiness {
    private final WorkspaceAccess access;
    private final PrintReadinessService prints;
    private final BillReadinessService bills;

    List<Template> templates(String application) {
        return access.allowed("PRINT", true) ? prints.templates(application, access.allowed("REPORT", true)) : List.of();
    }

    void inspect(WorkspaceReadinessForm form, List<Template> templates, ReadinessSubject subject, List<Item> items) {
        var scenario = form.scenario();
        if (!scenario.printing() && scenario != Scenario.REPORT_EXPORT) {
            return;
        }
        var source = new ReadinessCheck(new Choice(form.objectKey(), "输出来源", null), items);
        if (scenario.printing()) {
            if (!access.allowed("PRINT", true)) {
                source.review("打印模板", "需有权人员核对模板和输出环境", "NONE");
                return;
            }
            var matches = templates.stream().filter(item -> item.report() == (scenario == Scenario.REPORT_PRINT) && item.source().equals(form.objectKey())
                    && (form.taskKey() == null || form.taskKey().equals(item.key()))).toList();
            boolean enabled = matches.stream().anyMatch(Template::enabled);
            if (matches.isEmpty()) {
                source.block("打印模板", "当前来源没有匹配的已发布模板，请核对来源或重新选择", "PRINT");
            }
            if (enabled) {
                matches.stream().filter(item -> !item.enabled()).forEach(item -> templateCheck(item, items).review("打印模板", "模板已停用，仅检查同来源其他启用模板", "PRINT"));
            }
            verify(matches.stream().filter(item -> !enabled || item.enabled()).toList(), subject, items);
            if (prints.fontAvailable()) {
                source.pass("当前实例字体", "已找到可读字体文件，嵌入、字形覆盖与分页仍需实际输出", "NONE");
            } else {
                source.block("当前实例字体", "请配置允许嵌入的中文 TTF 字体并核对服务进程的读取权限", "NONE");
            }
        }
        if (!access.allowed("STORAGE", true)) {
            source.review("文件中心", "需有权人员核对存储配置", "NONE");
        } else if (!prints.storageConfigured()) {
            source.block("文件中心", "未取得可用存储配置，请先检查文件存储设置", "STORAGE");
        } else {
            source.pass("文件中心", "当前实例已解析存储配置，未连接存储或试写文件", "STORAGE");
        }
        source.review("实际输出", "其他实例状态未知。请由业务岗位核对容量、生成和跨实例领取，领取时重新验证组织、权限和快照", "NONE");
    }

    private static ReadinessCheck templateCheck(Template template, List<Item> items) {
        return new ReadinessCheck(new Choice(template.key(), template.name(), null), items).at("模板来源", template.version());
    }

    private void verify(List<Template> selected, ReadinessSubject subject, List<Item> items) {
        if (selected.isEmpty()) {
            return;
        }
        var source = selected.getFirst();
        try {
            var results = prints.verify(selected);
            var fields = source.report() || subject == null || !subject.active() || subject.admin() || results.stream().noneMatch(item -> item.error() == null)
                    ? BillFieldAccess.UNRESTRICTED
                    : bills.fields(source.source(), subject.orgId(), subject.userId());
            for (var result : results) {
                var template = result.template();
                var check = templateCheck(template, items);
                if (result.error() != null) {
                    check.block("打印模板", result.error(), "PRINT");
                    continue;
                }
                check.pass("打印模板", "已启用，来源 " + template.source() + " 第 " + template.sourceVersion() + " 版，已核对版式和字段绑定", "PRINT");
                for (var column : result.columns()) {
                    if (!"$number".equals(column.field()) && !fields.readable(column.field())) {
                        check.at(column.position() + " / " + column.field(), template.version())
                                .block("打印字段", "该字段或依赖项不可读，请核对 " + template.source() + " 的字段权限", "PRINT");
                    }
                }
            }
        } catch (BizException failure) {
            selected.forEach(item -> templateCheck(item, items).block("打印模板", failure.getMsg(), "PRINT"));
        }
    }
}
