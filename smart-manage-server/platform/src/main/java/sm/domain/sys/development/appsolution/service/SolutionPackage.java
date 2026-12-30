package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import sm.domain.sys.development.appsolution.model.form.SolutionFlowForm;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 清单中只保存来源版本和身份。所有本地版本、部署依赖、受管关系都由目标端重新核准。 */
record SolutionPackage(Manifest manifest, Map<String, JsonNode> definitions, String digest) {
    static final String BILL = "BILL";
    static final String RULE = "RULE";

    static final String FLOW = "FLOW";

    record Member(String kind, String key, String name, int version, int schemaVersion, String digest, Map<String, String> referenceSources) {
        String path() {
            // 流程编码可含中文、斜线等。ZIP 文件名与可编辑文本隔离，原编码仅存在于清单和正文。
            if (FLOW.equals(kind)) {
                return "flows/" + SolutionArchive.hash(key) + ".json";
            }
            return (BILL.equals(kind) ? "bills/" : "conversions/") + key + ".json";
        }
    }

    record Manifest(int formatVersion, String number, String lineage, String name, String application,
            String release, String description, List<Member> members) {
        List<Member> ofKind(String kind) {
            return members.stream().filter(item -> kind.equals(item.kind())).toList();
        }

        boolean hasFlows() {
            return formatVersion == 2;
        }

        String confirmationKey(Member member) {
            return hasFlows() ? member.kind() + ":" + member.key() : member.key();
        }

        Selection selection() {
            return new Selection(ofKind(BILL).stream().map(Member::key).toList(), ofKind(RULE).stream().map(Member::key).toList(),
                    ofKind(FLOW).stream().map(item -> new SolutionFlowForm(item.key(), item.version())).toList());
        }

        void verify() {
            check(formatVersion == 1 || formatVersion == 2, "不支持的应用方案包格式");
            SolutionChecks.identity(number, name, application);
            SolutionChecks.uuid(lineage);
            SolutionChecks.release(release);
            check(description != null && description.length() <= 500 && description.indexOf(0) < 0, "请填写有效的版本说明，最多500字");
            check(members != null && members.size() <= 100, "方案资源清单无效");
            for (var item : members) {
                check(item != null && item.name() != null && !item.name().isBlank() && item.name().length() <= (FLOW.equals(item.kind()) ? 120 : 100) && item.name().indexOf(0) < 0
                        && item.version() > 0 && item.digest() != null && item.digest().matches("[a-f0-9]{64}"), "方案成员信息不完整");
                check(BILL.equals(item.kind()) && item.schemaVersion() == 2 || (RULE.equals(item.kind()) || FLOW.equals(item.kind())) && item.schemaVersion() == 1, "不支持的资源类型或格式版本");
                check(item.referenceSources() != null && (BILL.equals(item.kind()) || item.referenceSources().isEmpty())
                        && item.referenceSources().values().stream().allMatch(source -> "CODE".equals(source) || "METADATA".equals(source)), "成员引用来源无效");
            }
            check(hasFlows() == !ofKind(FLOW).isEmpty(), "方案格式与流程成员不匹配");
            selection().verify(application);
        }
    }

    JsonNode definition(Member member) {
        return definitions.get(member.path());
    }

    ConversionDelivery.Resource rule(Member member) {
        var body = definition(member);
        var source = endpoint(body.path("source"));
        var target = endpoint(body.path("target"));
        var item = new ConversionDelivery.Item(member.key(), member.name(), source.key(), target.key(), source.version(), target.version(), member.version(), false);
        return new ConversionDelivery.Resource(item, body.toString());
    }

    // 先在来源命名空间核对规则快照的一致性，不能用目标端重绑掩盖来源端过期绑定。
    private Member endpoint(JsonNode node) {
        return manifest.ofKind(BILL).stream().filter(item -> item.key().equals(node.path("objectKey").asString(""))
                && node.path("version").isInt() && node.path("version").intValue() == item.version()).findFirst()
                .orElseThrow(() -> new sm.system.exception.BizException(sm.system.response.ResultEnum.PARAM_ERROR, "规则两端须选入方案且引用所选单据发布版本，请核对来源规则"));
    }
}
