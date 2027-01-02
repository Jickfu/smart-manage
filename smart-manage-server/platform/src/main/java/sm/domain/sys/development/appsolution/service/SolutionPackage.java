package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.JsonNode;

import sm.domain.sys.development.appsolution.model.form.SolutionFlowForm;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 清单中只保存来源版本和身份。所有本地版本、部署依赖、受管关系都由目标端重新核准。 */
record SolutionPackage(Manifest manifest, Map<String, JsonNode> definitions, String digest, Map<String, ReportDefinition> reports, HomeLayout home, Map<String, sm.domain.sys.development.billprint.contract.PrintTemplate> prints) {
    static final String BILL = "BILL";
    static final String RULE = "RULE";
    static final String FLOW = "FLOW";
    static final String REPORT = "REPORT";
    static final String PRINT = "PRINT";
    static final String HOME = "HOME";
    // 代码资料目前只提供普通只读投影，分组依赖和树形结构由设计资料发布器维护。
    private static final Pattern SOURCE = Pattern.compile(
            "CODE|METADATA|(?:MASTER_DATA:(?:FLAT|GROUPED|TREE)|CODE_MASTER_DATA:FLAT):(?:ORGANIZATION|GLOBAL)");

    /** 旧目录只认识单据列表。即使没有报表成员，只要入口指向报表也必须使用新格式。 */
    static boolean requiresReportFormat(List<Member> members, SolutionDirectory directory) {
        return members.stream().anyMatch(member -> REPORT.equals(member.kind()) || PRINT.equals(member.kind()) || HOME.equals(member.kind()))
                || directory != null && !directory.reportKeys().isEmpty();
    }

    record Member(String kind, String key, String name, int version, int schemaVersion, String digest, Map<String, String> referenceSources) {
        boolean validReferences() {
            if (referenceSources == null || referenceSources.isEmpty()) {
                return referenceSources != null;
            }
            return switch (kind) {
                case BILL -> referenceSources.values().stream().allMatch(source -> source != null && SOURCE.matcher(source).matches());
                case REPORT -> schemaVersion == 2 && referenceSources.size() == 1 && referenceSources.containsValue("CODE");
                case RULE -> referenceSources.size() == 1 && referenceSources.values().stream()
                        .allMatch(source -> source != null && source.matches("CODE:(HEAD|ROWS):[A-Z_,]{1,128}"));
                default -> false;
            };
        }

        // 同一目录的对象共用成员键、归档路径与安装基线。格式号区分正文，旧平台遇到资料会拒绝安装。
        String objectKind() {
            if (!BILL.equals(kind)) {
                return null;
            }
            return schemaVersion == 3 || schemaVersion == 5 || schemaVersion == 7 || schemaVersion == 9 ? "MASTER_DATA" : BILL;
        }

        String path() {
            // 流程编码可含中文、斜线等。ZIP 文件名与可编辑文本隔离，原编码仅存在于清单和正文。
            return switch (kind) {
                case BILL -> "bills/" + key + ".json";
                case RULE -> "conversions/" + key + ".json";
                case FLOW -> "flows/" + SolutionArchive.hash(key) + ".json";
                case REPORT -> "reports/" + key + ".json";
                case PRINT -> "prints/" + key + ".json";
                case HOME -> "home.json";
                default -> throw new IllegalArgumentException("无效的方案成员类型");
            };
        }
    }

    record Manifest(int formatVersion, String number, String lineage, String name, String application,
            String release, String description, List<Member> members, @JsonInclude(JsonInclude.Include.NON_NULL) SolutionDirectory directory,
            @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, List<SolutionMigrations.Revision>> migrations) {
        List<Member> ofKind(String kind) {
            return members.stream().filter(item -> kind.equals(item.kind())).toList();
        }

        boolean hasFlows() {
            return members.stream().anyMatch(item -> FLOW.equals(item.kind()));
        }

        String confirmationKey(Member member) {
            // 版本确认仍沿用既有页面契约。无目录、流程和报表时只提交成员键，与包内升级路径无关。
            return directory == null && !hasFlows() && !requiresReportFormat(members, null) ? member.key() : member.kind() + ":" + member.key();
        }

        Selection selection() {
            return new Selection(ofKind(BILL).stream().map(Member::key).toList(), ofKind(RULE).stream().map(Member::key).toList(),
                    ofKind(FLOW).stream().map(item -> new SolutionFlowForm(item.key(), item.version())).toList(),
                    ofKind(REPORT).stream().map(Member::key).toList(), ofKind(PRINT).stream().map(Member::key).toList());
        }

        void verify() {
            check(formatVersion >= 1 && formatVersion <= 5, "不支持的应用方案包格式");
            check(formatVersion >= 4 || (formatVersion == 3) == (directory != null), "方案格式与目录声明不匹配");
            SolutionChecks.identity(number, name, application);
            SolutionChecks.uuid(lineage);
            SolutionChecks.release(release);
            check(description != null && description.length() <= 500 && description.indexOf(0) < 0, "请填写有效的版本说明，最多500字");
            // 除最多 100 个手选资源外，目录可自动携带一份首页。
            check(members != null && members.size() <= 101, "方案资源清单无效");
            for (var item : members) {
                check(item != null && item.name() != null && !item.name().isBlank() && item.name().length() <= (FLOW.equals(item.kind()) ? 120 : 100) && item.name().indexOf(0) < 0
                        && item.version() > 0 && item.digest() != null && item.digest().matches("[a-f0-9]{64}"), "方案成员信息不完整");
                check(BILL.equals(item.kind()) && (item.schemaVersion() >= 2 && item.schemaVersion() <= 11)
                        || REPORT.equals(item.kind()) && (item.schemaVersion() == 1 || item.schemaVersion() == 2)
                        || RULE.equals(item.kind()) && (item.schemaVersion() == 1 || item.schemaVersion() == 2)
                        || (FLOW.equals(item.kind()) || HOME.equals(item.kind()) || PRINT.equals(item.kind())) && item.schemaVersion() == 1, "不支持的资源类型或格式版本");
                check(item.validReferences(), "成员引用来源无效");
            }
            check(formatVersion >= 3 || (formatVersion == 2) == hasFlows(), "方案格式与流程成员不匹配");
            var homes = ofKind(HOME);
            check(homes.isEmpty() || directory != null && homes.size() == 1 && application.equals(homes.getFirst().key())
                    && "应用首页".equals(homes.getFirst().name()), "首页须随所属应用目录交付且只能有一份");
            Selection selected = selection();
            selected.verify(application);
            if (directory != null) {
                directory.verify(application, selected);
            }
            check(formatVersion == 5 || (formatVersion == 4) == requiresReportFormat(members, directory), "方案格式与报表或首页声明不匹配");
            SolutionMigrations.verify(this);
        }
    }

    JsonNode definition(Member member) {
        return definitions.get(member.path());
    }

    ConversionDelivery.Resource rule(Member member) {
        var body = definition(member);
        check(member.schemaVersion() == (body.path("grouping").isObject() ? 2 : 1), "分组设置与规则格式号不符");
        var source = endpoint(body.path("source"), member);
        var target = endpoint(body.path("target"), member);
        var codeKey = member.referenceSources().keySet().stream().findFirst().orElse(null);
        check(codeKey == null || codeKey.equals(source.key()) != codeKey.equals(target.key()), "包外代码单据必须对应规则的一端");
        var item = new ConversionDelivery.Item(member.key(), member.name(), source.key(), target.key(), source.version(), target.version(), member.version(), false, codeKey);
        return new ConversionDelivery.Resource(item, body.toString(), member.referenceSources());
    }

    private record Endpoint(String key, int version) {
    }

    // 先在来源命名空间核对规则快照的一致性，不能用目标端重绑掩盖来源端过期绑定。
    private Endpoint endpoint(JsonNode node, Member rule) {
        String key = node.path("objectKey").asString("");
        int version = node.path("version").isInt() ? node.path("version").intValue() : 0;
        var object = manifest.ofKind(BILL).stream().filter(item -> item.key().equals(key)).findFirst().orElse(null);
        if (rule.referenceSources().containsKey(key)) {
            check(object == null && version > 0 && !key.isBlank(), "方案不能接管代码单据，请核对规则依赖");
        } else {
            check(object != null && BILL.equals(object.objectKind()) && version == object.version(),
                    "规则两端的设计单据须选入方案且引用所选单据发布版本，请核对来源规则");
        }
        return new Endpoint(key, version);
    }
}
