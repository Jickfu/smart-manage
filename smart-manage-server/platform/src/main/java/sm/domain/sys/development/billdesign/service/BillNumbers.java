package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.NumberPublication;
import sm.domain.sys.base.numberrule.contract.NumberPublication.Kind;
import sm.domain.sys.base.numberrule.contract.NumberPublication.Target;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 发布和取号的对象适配。引用键、唯一范围和日期来源由已验证的设计决定。 */
@Component
@RequiredArgsConstructor
class BillNumbers {
    private final NumberPublication publication;
    private final NumberGenerator generator;
    private final JdbcTemplate jdbc;

    static void validate(BillDefinitionForm model) {
        var numbering = model.numbering();
        if (numbering == null) {
            return;
        }
        if ("LOCAL".equals(numbering.source())) {
            check(numbering.scopeType() == null && numbering.resetPeriod() == null && numbering.startValue() == null && numbering.segments() == null,
                    "本地编号只声明绑定方式，规则由目标环境维护");
            return;
        }
        check("MANAGED".equals(numbering.source()), "请选择自动编号的规则来源");
        check("GLOBAL".equals(numbering.scopeType()) || "ORG".equals(numbering.scopeType()), "请选择流水作用域");
        check(!model.hasMasterData() || !model.masterData().global() || "GLOBAL".equals(numbering.scopeType()), "全局共享资料必须使用全局流水");
        check(numbering.startValue() != null && numbering.startValue() > 0, "编号起始值必须为正整数");
        check(numbering.segments() != null && !numbering.segments().isEmpty() && numbering.segments().size() <= 20, "请设置1到20个编号格式段");
        int expected = 1;
        for (var segment : numbering.segments()) {
            check(segment != null && Integer.valueOf(expected++).equals(segment.sort()) && segment.segmentType() != null, "编号格式段类型或顺序无效");
        }
    }

    /** 返回本次发布后能否直接取号。首次登记允许先发布，是否同时投用由交付计划检查。 */
    boolean preflight(BillDefinitionForm installed, BillDefinitionForm next) {
        if (next.numbering() != null || installed != null && installed.numbering() != null) {
            var proposed = target(next);
            boolean available = publication.preflight(target(installed), proposed);
            // 首次登记后才能在本环境配置默认规则。既有上线对象则不能因升级丢失取号能力。
            if (installed != null && !available) {
                check(Boolean.FALSE.equals(jdbc.queryForObject("""
                        SELECT EXISTS (SELECT FROM t_sys_feature feature JOIN t_sys_app app ON feature.app_id=app.id
                         WHERE feature.feature_key=? AND app.enabled)
                        """, Boolean.class, proposed.featureKey())), "已上线对象没有有效的本地编号规则，请先下线配置或使用随方案编号：" + next.name());
            }
            return available;
        }
        return true;
    }

    void publish(BillDefinitionForm installed, BillDefinitionForm next, long featureId, long actor) {
        if (next.numbering() != null || installed != null && installed.numbering() != null) {
            publication.publish(target(installed), target(next), featureId, actor);
        }
    }

    boolean ready(BillDefinitionForm model) {
        return model.numbering() == null || publication.ready(target(model));
    }

    private static Target target(BillDefinitionForm model) {
        if (model == null) {
            return null;
        }
        var kind = !model.hasMasterData() ? Kind.BILL : model.masterData().global() ? Kind.MASTER_GLOBAL : Kind.MASTER_ORG;
        String feature = model.objectKey().replace('.', '/');
        var settings = model.numbering();
        return settings == null
                ? new Target(feature, model.name(), kind, null, null, null, null, null)
                : new Target(feature, model.name(), kind, settings.source(), settings.scopeType(), settings.resetPeriod(), settings.startValue(), settings.segments());
    }

    String next(BillDefinitionForm model, long orgId, LocalDate bizDate) {
        var reference = target(model).referenceKey();
        var context = NumberGenerationContext.forOrganization(orgId, model.hasMasterData() ? null : bizDate);
        boolean global = model.hasMasterData() && model.masterData().global();
        String name = table(model, model.entities().getFirst());
        // 切换规则后可能碰到旧手工编码。查询覆盖唯一约束的全部行，不受本人、资料启停或列表条件影响。
        String sql = "SELECT EXISTS (SELECT FROM " + name + " WHERE number=?" + (global ? "" : " AND org_id=?") + ")";
        for (int attempt = 0; attempt < 100; attempt++) {
            String candidate = generator.nextNumber(reference, context);
            Object[] args = global ? new Object[]{candidate} : new Object[]{candidate, orgId};
            if (Boolean.FALSE.equals(jdbc.queryForObject(sql, Boolean.class, args))) {
                return candidate;
            }
        }
        throw new BizException(ResultEnum.UNIQUE_CONFLICT, "连续生成的100个编号已被占用，请检查编号规则和起始值");
    }
}
