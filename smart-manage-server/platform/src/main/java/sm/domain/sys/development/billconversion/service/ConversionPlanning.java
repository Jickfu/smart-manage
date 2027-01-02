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

    /** 包内设计对象可能刚发布、尚未投用。安装只检查方案已经核准的对象，不开放运行入口。 */
    ConversionSnapshot lockDelivery(ConversionRuleForm rule) {
        compiler.checkStructure(rule, List.of());
        var source = gateway.lockDefinition(rule.source().objectKey(), rule.source().version());
        var target = gateway.lockDefinition(rule.target().objectKey(), rule.target().version());
        return snapshot(rule, source, target);
    }

    BillDescriptor externalCode(ConversionRuleForm.Endpoint endpoint) {
        var current = gateway.describeCodeBill(endpoint.objectKey());
        check(current.version() == endpoint.version(), "包外代码单据版本不匹配：" + endpoint.objectKey() + "，需要第 " + endpoint.version() + " 版");
        return current;
    }

    static ConversionSnapshot snapshot(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target) {
        check(source.operations().containsAll(List.of(Operation.QUERY, Operation.READ)), "源对象须支持查询和整单读取");
        check(target.operations().containsAll(List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT)), "目标对象须支持新增和准备草稿");
        check(target.supportsPushReceipt(), "目标代码单据未开放分录写入回执，请联系提供方");
        return new ConversionSnapshot(rule, source, target);
    }

    ConversionCompiler.Plan compile(ConversionSnapshot snapshot, List<Probe> probes, List<ConversionIssueVO> issues) {
        var plan = compileDefinition(snapshot, probes, issues);
        if (issues.isEmpty()) {
            ConversionConstants.validate(gateway, snapshot, issues);
        }
        return issues.isEmpty() ? plan : null;
    }

    /** 投用检查只核对结构、表达式和已登记扩展。固定资料的实际可读性留给执行身份检查。 */
    ConversionCompiler.Plan compileDefinition(ConversionSnapshot snapshot, List<Probe> probes, List<ConversionIssueVO> issues) {
        var plan = compiler.compile(snapshot.rule(), snapshot.source(), snapshot.target(), probes, issues);
        plugins.validate(snapshot, issues);
        return plan;
    }
}
