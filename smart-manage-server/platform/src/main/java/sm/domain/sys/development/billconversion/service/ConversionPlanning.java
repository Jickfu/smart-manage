package sm.domain.sys.development.billconversion.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Probe;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 试算、发布和执行共用表达式、插件绑定、资料权限检查。 */
@Component
@RequiredArgsConstructor
class ConversionPlanning {
    private final ConversionCompiler compiler;
    private final ConversionPlugins plugins;
    private final BillObjectGateway gateway;

    ConversionSnapshot lock(ConversionRuleForm rule, List<Probe> probes) {
        compiler.checkStructure(rule, probes);
        var source = gateway.lockDefinition(rule.source().objectKey(), rule.source().version());
        var target = gateway.lockTargetDefinition(source.objectKey(), rule.target().objectKey(), rule.target().version());
        return snapshot(rule, source, target);
    }

    static ConversionSnapshot snapshot(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target) {
        check(source.operations().containsAll(List.of(Operation.QUERY, Operation.READ)), "源对象须支持查询和整单读取");
        check(target.operations().containsAll(List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT)), "目标对象须支持新增和准备草稿");
        return new ConversionSnapshot(rule, source, target);
    }

    ConversionCompiler.Plan compile(ConversionSnapshot snapshot, List<Probe> probes, List<ConversionIssueVO> issues) {
        var plan = compiler.compile(snapshot.rule(), snapshot.source(), snapshot.target(), probes, issues);
        plugins.validate(snapshot, issues);
        if (issues.isEmpty()) {
            ConversionConstants.validate(gateway, snapshot, issues);
        }
        return issues.isEmpty() ? plan : null;
    }
}
