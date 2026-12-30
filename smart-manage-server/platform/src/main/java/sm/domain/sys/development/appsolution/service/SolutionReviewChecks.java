package sm.domain.sys.development.appsolution.service;

import java.util.HashSet;
import java.util.Set;

import sm.domain.sys.development.appsolution.model.entity.SolutionCandidateEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionReviewForm;
import sm.system.workflow.WorkflowReview.Settings;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

/** 校验候选命令和设置结构。资料有效性、启动条件及审批资格由工作流按目标环境判定。 */
final class SolutionReviewChecks {
    static final String INSTALLED = "INSTALLED";
    static final String DRAFT = "DRAFT";
    static final String APPROVED = "APPROVED";
    static final String DISCARDED = "DISCARDED";

    private SolutionReviewChecks() {
    }

    static void request(SolutionReviewForm form) {
        check(form.id() == null ? form.version() == null && form.content() != null : form.version() != null && form.content() == null,
                "新建候选需选择流程方案包，已有候选仅能修改本地设置");
        settings(form.settings());
    }

    static SolutionCandidateEntity require(SolutionCandidateEntity entity, Integer version) {
        check(entity != null, "方案候选不存在");
        check(!DISCARDED.equals(entity.getStatus()), "已放弃的候选不能继续审核");
        check(!INSTALLED.equals(entity.getStatus()), "该候选已安装，请查看执行记录");
        current(version == null || version.equals(entity.getVersion()));
        return entity;
    }

    private static boolean fits(String value, int length) {
        return value != null && !value.isBlank() && value.length() <= length && value.indexOf(0) < 0;
    }

    // 按来源表 varchar 的字符数检查。长角色编码和补充平面字符不能因浏览器或 Java 的编码长度被截断。
    private static boolean validReference(String kind, String number) {
        int limit = "ROLE".equals(kind) ? 255 : "USER".equals(kind) ? 100 : 0;
        return number != null && !number.isBlank() && number.indexOf(0) < 0 && number.codePointCount(0, number.length()) <= limit;
    }

    private static void settings(Settings settings) {
        check(settings != null && settings.mappings() != null && settings.routes() != null && settings.samples() != null && settings.authorizations() != null, "请填写完整的候选设置");
        check(settings.mappings().size() <= 10000 && settings.routes().size() <= 100 && settings.samples().size() <= 100 && settings.authorizations().size() <= 100,
                "一个候选最多包含10000条映射、100条适用方案、100个样例和100个流程授权");
        var mapped = new HashSet<String>();
        for (var item : settings.mappings()) {
            check(item != null && validReference(item.kind(), item.number())
                    && (item.targetId() == null || item.targetId() > 0), "人员或角色映射格式无效");
            check(mapped.add(item.kind() + "/" + item.number()), "同一来源资料不能重复指定目标");
        }
        var bindings = new HashSet<Long>();
        for (var route : settings.routes()) {
            // 启动条件长度和结构由工作流的同一个条件解析器检查，确保现场可用的条件能原样沿用。
            check(route != null && fits(route.flow(), 80) && (route.name() == null || route.name().length() <= 120 && route.name().indexOf(0) < 0), "流程或适用方案名称无效");
            check("ORG".equals(route.scope()) || "ALL".equals(route.scope()) && route.orgId() == null && !route.includeChildren(), "请选择明确的适用组织范围");
            check(route.bindingId() == null ? route.bindingVersion() == null : route.bindingId() > 0 && route.bindingVersion() != null && bindings.add(route.bindingId()),
                    "本地适用方案必须指定版本且只能调整一次");
        }
        for (var sample : settings.samples()) {
            check(sample != null && fits(sample.business(), 112) && sample.variables() != null && sample.variables().size() <= 500
                    && sample.variables().entrySet().stream().allMatch(entry -> fits(entry.getKey(), 128) && entry.getValue() != null && entry.getValue().length() <= 65536),
                    "样例单据或试算字段无效");
        }
        Set<String> flows = new HashSet<>();
        check(settings.authorizations().stream().allMatch(flow -> fits(flow, 80) && flows.add(flow)), "自动执行授权须指定有效且不重复的流程");
    }
}
