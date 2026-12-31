package sm.domain.sys.development.formula.service;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillScript;
import sm.domain.sys.development.billdesign.contract.BillScriptFactory;
import sm.domain.sys.development.formula.contract.FormulaFunction;
import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;

/** 已部署脚本函数示例。只复用单据的受限运行环境，不向公式开放脚本正文或服务网关。 */
@Component
class TextScriptFunction implements FormulaFunction {
    @BillScript(key = "normalizeText.v1", name = "整理文本", events = "formula", supportsPreparation = true, parameters = @BillScript.Param(key = "text", name = "原文", types = "TEXT"), source = "return {text:fields.text.trim()};")
    private static class Declaration {
    }

    private final BillScriptFactory.Program program;

    TextScriptFunction(BillScriptFactory factory) {
        program = factory.create(Declaration.class);
    }

    @Override
    public FormulaSignature signature() {
        return new FormulaSignature(program.key(), program.name(), "文本", "去除首尾空白", "SCRIPT", List.of(new Parameter("text", "原文", "TEXT")), "TEXT", null);
    }

    @Override
    public Object apply(List<Object> arguments) {
        return program.evaluate(Map.of("text", arguments.getFirst())).get("text");
    }
}
