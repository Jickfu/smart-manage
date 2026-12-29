package sm.domain.sys.development.billconversion.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Probe;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;

/** 试算、发布和执行共用表达式、插件绑定、资料权限检查。 */
@Component
@RequiredArgsConstructor
class ConversionPlanning {
    private final ConversionCompiler compiler;
    private final ConversionPlugins plugins;
    private final BillObjectGateway gateway;

    ConversionCompiler.Plan compile(ConversionSnapshot snapshot, List<Probe> probes, List<ConversionIssueVO> issues) {
        var plan = compiler.compile(snapshot.rule(), snapshot.source(), snapshot.target(), probes, issues);
        plugins.validate(snapshot, issues);
        if (issues.isEmpty()) {
            ConversionConstants.validate(gateway, snapshot, issues);
        }
        return issues.isEmpty() ? plan : null;
    }
}
