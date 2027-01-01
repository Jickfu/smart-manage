package sm.domain.sys.development.report.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.common.DesignApplications;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.model.vo.ReportCatalogVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 本地设计与跨环境交付共用约束，交付只能重绑已校验的目标环境版本。 */
final class ReportChecks {
    private static final String PART = DesignApplications.NUMBER_PATTERN;
    private ReportChecks() {
    }

    static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    static void current(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "报表、首页或依赖版本已变化，请刷新后重试");
        }
    }

    static boolean allowed(String key, boolean administrator, Set<String> grants) {
        return administrator || grants.contains(key.replace('.', ':') + ":query");
    }

    static String[] parts(String application) {
        check(application != null && application.matches(PART + "\\." + PART), "应用编码无效");
        return application.split("\\.");
    }

    static String application(String key) {
        check(DesignApplications.pageKey(key), "请提供完整的报表或单据编码，不能使用保留名称");
        return key.substring(0, key.lastIndexOf('.'));
    }

    static String validate(ReportDefinition model) {
        check(model != null, "请提供报表定义");
        String app = application(model.reportKey());
        check(application(model.objectKey()).equals(app) && !model.reportKey().equals(model.objectKey()) && model.sourceVersion() > 0, "请选择同应用已发布单据，报表编码应与单据不同");
        check(label(model.name()), "报表名称应为 1 至 60 个字符");
        check("STATUS".equals(model.grouping()) || "MONTH".equals(model.grouping()), "请选择按状态或月份分组");
        check("MONTH".equals(model.period()) || "YEAR".equals(model.period()), "请选择本月或本年");
        return app;
    }

    private static boolean label(String name) {
        return name != null && !name.isBlank() && name.strip().equals(name) && name.length() <= 60;
    }

    static ReportCatalogVO.Source source(BillDescriptor descriptor) {
        check(descriptor != null && "METADATA".equals(descriptor.definitionSource()) && descriptor.masterData() == null, "仅支持已发布的设计单据");
        var fields = descriptor.fields().stream().filter(field -> "INTEGER".equals(field.type()) || "DECIMAL".equals(field.type()))
                .map(field -> new ReportCatalogVO.Field(field.id(), field.name(), field.type(), "INTEGER".equals(field.type()) ? 0 : Objects.requireNonNullElse(field.scale(), 2))).toList();
        return new ReportCatalogVO.Source(descriptor.objectKey(), descriptor.name(), descriptor.version(), descriptor.operations().contains(BillDescriptor.Operation.WORKFLOW), fields);
    }

    static ReportDefinition bind(ReportDefinition model, BillDescriptor descriptor) {
        validate(model);
        var source = source(descriptor);
        check(source.objectKey().equals(model.objectKey()), "报表来源与单据不匹配");
        var statuses = model.statuses();
        var available = source.workflow() ? Set.of("A", "B", "C") : Set.of("A", "B");
        check(statuses != null && statuses.size() <= 3 && statuses.stream().allMatch(status -> status != null && available.contains(status)) && new HashSet<>(statuses).size() == statuses.size(), "状态无效或重复");
        var unit = model.unit() == null || model.unit().isBlank() ? null : model.unit().strip();
        check(unit == null || unit.length() <= 12, "计量单位不能超过 12 个字符");
        if (model.fieldId() == null) {
            check(model.fieldType() == null && model.scale() == null && unit == null, "仅统计单据数时不能指定数值字段或单位");
        } else {
            check(source.fields().stream().anyMatch(field -> field.id().equals(model.fieldId()) && field.type().equals(model.fieldType()) && Objects.equals(field.scale(), model.scale())), "数值字段不存在或类型、精度已变化，请重新选择");
        }
        return new ReportDefinition(model.reportKey(), model.name(), model.objectKey(), source.version(), model.fieldId(), model.fieldType(), model.scale(), unit, model.grouping(), List.copyOf(statuses), model.period());
    }

    static HomeLayout layout(String application, HomeLayout home, Map<String, ReportDefinition> reports) {
        parts(application);
        check(home != null && home.cards() != null && home.cards().size() <= 16, "首页最多可配置 16 张卡片");
        for (var card : home.cards()) {
            check(card != null && application.equals(application(card.reportKey())) && label(card.title()) && card.span() >= 1 && card.span() <= 4, "请核对卡片所属应用、标题和宽度");
            var report = reports.get(card.reportKey());
            check(report != null && card.reportKey().equals(report.reportKey()), "首页引用了未发布或未纳入方案的报表：" + card.reportKey());
            check("COUNT".equals(card.kind()) || "CHART".equals(card.kind()) || "TOTAL".equals(card.kind()) && report.fieldId() != null, "卡片类型或合计指标无效");
        }
        return new HomeLayout(List.copyOf(home.cards()));
    }

    static BillStatistics.Spec spec(ReportDefinition report) {
        return new BillStatistics.Spec(report.objectKey(), report.sourceVersion(), report.fieldId(), report.fieldType(), report.scale(), report.grouping(), report.statuses());
    }
}
