package sm.domain.sys.development.appsolution.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Member;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillFormPlugin;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery.Published;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.BILL;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.FLOW;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.HOME;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.REPORT;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.RULE;

@Component
@RequiredArgsConstructor
class SolutionArchive {
    private static final int LIMIT = 2 * 1024 * 1024;
    private static final int EXPANDED_LIMIT = 12 * 1024 * 1024;
    private static final String HEADER = "manifest.json";
    private final JsonMapper json;

    /** 只核对清单与正文的最低格式。具体字段关系仍由单据模块在安装预检中决定。 */
    private static boolean usesAdvancedFields(JsonNode body) {
        for (var section : body.path("entities").values()) {
            var fields = section.path("fields").values();
            for (var field : fields) {
                var rules = field.path("rules");
                String type = field.path("type").asString("");
                if ("DATETIME".equals(type) || rules.hasNonNull("selection") || rules.hasNonNull("onlyEmpty")
                        || "REFERENCE".equals(rules.path("defaultSource").asString("")) &&
                                ("BOOLEAN".equals(type) || "ENUM".equals(type) || fields.stream().noneMatch(local -> local.path("id").equals(rules.path("defaultFieldId"))))) {
                    return true;
                }
            }
        }
        var view = body.path("listView");
        return List.of("quick", "common", "advanced").stream().flatMap(key -> view.path(key).values().stream()).anyMatch(path -> path.asString("").contains("."))
                || List.of("fixedFilters", "defaultFilters", "columns").stream().anyMatch(key -> view.path(key).values().stream()
                        .anyMatch(item -> item.path("path").asString("").contains(".") && (!"columns".equals(key) || item.path("filterable").asBoolean(false))));
    }

    record Flow(String key, String name, int version, String definition) {
    }

    byte[] create(AppSolutionEntity entity, String release, String description, List<BillDelivery.Snapshot> bills,
            List<ConversionDelivery.Resource> rules, List<Flow> flows) {
        return create(entity, release, description, bills, rules, flows, null);
    }

    byte[] create(AppSolutionEntity entity, String release, String description, List<BillDelivery.Snapshot> bills,
            List<ConversionDelivery.Resource> rules, List<Flow> flows, SolutionDirectory directory) {
        return create(entity, release, description, bills, rules, flows, directory, List.of(), null);
    }

    byte[] create(AppSolutionEntity entity, String release, String description, List<BillDelivery.Snapshot> bills,
            List<ConversionDelivery.Resource> rules, List<Flow> flows, SolutionDirectory directory,
            List<Published<ReportDefinition>> reports, Published<HomeLayout> home) {
        return create(entity, release, description, bills, rules, flows, directory, reports, home, null);
    }

    byte[] create(AppSolutionEntity entity, String release, String description, List<BillDelivery.Snapshot> bills,
            List<ConversionDelivery.Resource> rules, List<Flow> flows, SolutionDirectory directory,
            List<Published<ReportDefinition>> reports, Published<HomeLayout> home, Map<String, List<SolutionMigrations.Revision>> migrations) {
        return create(entity, release, description, bills, rules, flows, directory, reports, home, migrations, List.of());
    }

    byte[] create(AppSolutionEntity entity, String release, String description, List<BillDelivery.Snapshot> bills,
            List<ConversionDelivery.Resource> rules, List<Flow> flows, SolutionDirectory directory, List<Published<ReportDefinition>> reports,
            Published<HomeLayout> home, Map<String, List<SolutionMigrations.Revision>> migrations, List<PrintDelivery.Published> prints) {
        var members = new ArrayList<Member>();
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (var bill : bills) {
            byte[] body = bill.definition().getBytes(StandardCharsets.UTF_8);
            var member = new Member(BILL, bill.objectKey(), bill.name(), bill.version(), bill.schemaVersion(), hash(body), bill.referenceSources());
            members.add(member);
            files.put(member.path(), body);
        }
        for (var rule : rules) {
            byte[] body = rule.definition().getBytes(StandardCharsets.UTF_8);
            var item = rule.item();
            var member = new Member(RULE, item.number(), item.name(), item.version(), json.readTree(body).path("grouping").isObject() ? 2 : 1, hash(body), rule.externalCodes());
            members.add(member);
            files.put(member.path(), body);
        }
        for (var flow : flows) {
            byte[] body = flow.definition().getBytes(StandardCharsets.UTF_8);
            var member = new Member(FLOW, flow.key(), flow.name(), flow.version(), 1, hash(body), Map.of());
            members.add(member);
            files.put(member.path(), body);
        }
        for (var report : reports) {
            var definition = report.definition();
            byte[] body = json.writeValueAsBytes(definition);
            boolean external = definition.lines() != null && bills.stream().noneMatch(bill -> bill.objectKey().equals(definition.objectKey()));
            var member = new Member(REPORT, definition.reportKey(), definition.name(), report.version(), definition.lines() == null ? 1 : 2, hash(body), external ? Map.of(definition.objectKey(), "CODE") : Map.of());
            members.add(member);
            files.put(member.path(), body);
        }
        for (var print : prints) {
            var definition = print.definition();
            byte[] body = json.writeValueAsBytes(definition);
            var member = new Member(SolutionPackage.PRINT, definition.key(), definition.name(), print.version(), 1, hash(body), Map.of());
            members.add(member);
            files.put(member.path(), body);
        }
        if (home != null) {
            byte[] body = json.writeValueAsBytes(home.definition());
            var member = new Member(HOME, entity.getApplication(), "应用首页", home.version(), 1, hash(body), Map.of());
            members.add(member);
            files.put(member.path(), body);
        }
        int format = migrations != null ? 5 : SolutionPackage.requiresReportFormat(members, directory) ? 4 : directory != null ? 3 : flows.isEmpty() ? 1 : 2;
        var manifest = new Manifest(format, entity.getNumber(), entity.getLineage(), entity.getName(), entity.getApplication(), release, description, members, directory, migrations);
        manifest.verify();
        files.put(HEADER, json.writeValueAsBytes(manifest));
        check(files.values().stream().mapToLong(bytes -> bytes.length).sum() <= EXPANDED_LIMIT, "方案展开后不能超过12 MiB");
        try (var output = new ByteArrayOutputStream()) {
            try (var zip = new ZipOutputStream(output)) {
                for (var file : files.entrySet()) {
                    var entry = new ZipEntry(file.getKey());
                    entry.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
                    zip.putNextEntry(entry);
                    zip.write(file.getValue());
                    zip.closeEntry();
                }
            }
            check(output.size() <= LIMIT, "压缩后方案包不能超过2 MiB");
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("方案压缩失败", exception);
        }
    }

    SolutionPackage read(String content) {
        return parse(decode(content));
    }

    byte[] decode(String content) {
        check(content != null && content.length() <= (LIMIT + 2) / 3 * 4, "请选择不超过2 MiB 的方案 ZIP");
        try {
            return Base64.getDecoder().decode(content);
        } catch (IllegalArgumentException exception) {
            throw invalid(exception);
        }
    }

    SolutionPackage parse(byte[] bytes) {
        try {
            Map<String, byte[]> files = unpack(bytes);
            byte[] header = files.remove(HEADER);
            check(header != null, "缺少方案清单 manifest.json");
            var document = tree(header);
            check(document.isObject() && document.path("formatVersion").isInt() && document.path("members").isArray(), "方案清单格式错误");
            for (var member : document.path("members")) {
                check(member.path("version").isInt() && member.path("schemaVersion").isInt(), "成员版本和格式号须为整数");
            }
            if (document.has("migrations")) {
                SolutionMigrations.verifyTypes(document.path("migrations"));
            }
            if (document.hasNonNull("directory")) {
                var directory = document.path("directory");
                check(directory.path("application").path("seq").isInt() && directory.path("menus").isArray(), "应用目录结构无效");
                for (var menu : directory.path("menus")) {
                    check(menu.path("sort").isInt() && menu.path("enabled").isBoolean(), "菜单排序或启用状态无效");
                }
            }
            Manifest manifest = json.readerFor(Manifest.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(document);
            manifest.verify();
            Map<String, JsonNode> definitions = new LinkedHashMap<>();
            for (var item : manifest.members()) {
                byte[] file = files.remove(item.path());
                check(file != null && item.digest().equals(hash(file)), "文件缺失或摘要不符：" + item.path());
                var body = tree(file);
                check(body.isObject(), "资源正文格式错误：" + item.key());
                if (BILL.equals(item.kind())) {
                    check(item.key().equals(body.path("objectKey").asString("")) && item.name().equals(body.path("name").asString("")), "对象与清单不匹配：" + item.key());
                    check("MASTER_DATA".equals(item.objectKind()) == body.path("masterData").isObject(), "对象类型与清单格式号不匹配：" + item.key());
                    boolean extended = body.hasNonNull("numbering") || body.hasNonNull("attachments") || body.hasNonNull("dataPolicy") || body.hasNonNull("sourceLockedFields");
                    boolean behavior = body.hasNonNull("rules") || body.hasNonNull("commands") || body.path("plugins").values().stream().anyMatch(itemNode -> itemNode.hasNonNull("entityId") || BillFormPlugin.extended(itemNode.path("event").asString("")));
                    int format = body.path("masterData").isObject() ? 3 : 2;
                    boolean child = body.path("entities").values().stream().anyMatch(section -> section.hasNonNull("parentEntryId"));
                    boolean action = body.path("commands").values().stream().anyMatch(command -> "fillRemaining.v1".equals(command.path("handler").asString(""))
                            || command.hasNonNull("batchMode") || command.hasNonNull("notifyAfterCommit") || command.hasNonNull("steps"));
                    int expected = action ? 11 : child ? 10 : format + (usesAdvancedFields(body) ? 6 : behavior ? 4 : extended ? 2 : 0);
                    check(item.schemaVersion() == expected, "业务设置与清单格式号不匹配：" + item.key());
                }
                definitions.put(item.path(), body);
            }
            check(files.isEmpty(), "方案包内有未声明的文件");
            var reports = reports(manifest, definitions);
            var home = home(manifest, definitions, reports);
            var prints = new HashMap<String, PrintTemplate>();
            for (var member : manifest.ofKind(SolutionPackage.PRINT)) {
                var body = definitions.get(member.path());
                PrintTemplate print = json.readerFor(PrintTemplate.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(body);
                check(member.key().equals(print.key()) && member.name().equals(print.name()) && body.path("sourceVersion").isInt(), "模板与清单不匹配：" + member.key());
                check(manifest.ofKind(print.report() ? REPORT : BILL).stream().anyMatch(item -> item.key().equals(print.sourceKey()) && item.version() == print.sourceVersion()), "须同时交付模板绑定的单据或报表版本：" + member.key());
                prints.put(member.key(), print);
            }
            var result = new SolutionPackage(manifest, Map.copyOf(definitions), hash(bytes), reports, home, Map.copyOf(prints));
            manifest.ofKind(RULE).forEach(result::rule);
            return result;
        } catch (IOException | JacksonException | IllegalArgumentException exception) {
            throw invalid(exception);
        }
    }

    // 先核对来源端发布身份和版本，禁止用目标单据的现行版本掩盖来源报表已经过期的问题。
    private Map<String, ReportDefinition> reports(Manifest manifest, Map<String, JsonNode> definitions) {
        var reports = new HashMap<String, ReportDefinition>();
        for (var member : manifest.ofKind(REPORT)) {
            var body = definitions.get(member.path());
            check(body.path("sourceVersion").isInt() && (!body.hasNonNull("scale") || body.path("scale").isInt())
                    && body.path("statuses").isArray(), "报表来源版本、小数位或状态格式无效：" + member.key());
            ReportDefinition report = json.readerFor(ReportDefinition.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(body);
            check(member.key().equals(report.reportKey()) && member.name().equals(report.name()), "报表与清单不匹配：" + member.key());
            check(member.schemaVersion() == (report.lines() == null ? 1 : 2), "报表粒度与格式号不一致：" + member.key());
            boolean code = !member.referenceSources().isEmpty();
            check(!code || report.lines() != null && member.referenceSources().equals(Map.of(report.objectKey(), "CODE"))
                    && manifest.ofKind(BILL).stream().noneMatch(bill -> bill.key().equals(report.objectKey())), "报表代码来源声明与清单不一致");
            if (report.lines() != null && report.lines().chain()) {
                var rule = manifest.ofKind(RULE).stream().filter(item -> item.key().equals(report.lines().ruleNumber())).findFirst().orElse(null);
                check(rule != null, "业务链报表必须同时交付对应的分次下推规则：" + member.key());
                check(code == rule.referenceSources().containsKey(report.objectKey()) && SolutionPlanner.matchesMeasurement(definitions.get(rule.path()), report), "报表来源与计量规则不匹配：" + member.key());
            }
            check(code || manifest.ofKind(BILL).stream().anyMatch(bill -> BILL.equals(bill.objectKind()) && bill.key().equals(report.objectKey())
                    && bill.version() == report.sourceVersion()), "报表须引用包内同版本的设计单据：" + member.key());
            reports.put(member.key(), report);
        }
        return Map.copyOf(reports);
    }

    private HomeLayout home(Manifest manifest, Map<String, JsonNode> definitions, Map<String, ReportDefinition> reports) {
        var homes = manifest.ofKind(HOME);
        if (homes.isEmpty()) {
            return null;
        }
        var body = definitions.get(homes.getFirst().path());
        var cards = body.path("cards");
        check(cards.isArray() && cards.values().stream().allMatch(card -> card.path("span").isInt()
                && card.path("reportKey").isString() && reports.containsKey(card.path("reportKey").asString())), "首页卡片须引用同一方案的报表并指定有效的列数");
        return json.readerFor(HomeLayout.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(body);
    }

    private JsonNode tree(byte[] bytes) {
        return json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(bytes);
    }

    // 始终在内存解析，不依赖客户端声明的大小，不将任何路径解压到磁盘。
    private static Map<String, byte[]> unpack(byte[] bytes) throws IOException {
        int end = bytes.length - 22;
        check(bytes.length <= LIMIT && end > 0 && bytes[end] == 80 && bytes[end + 1] == 75 && bytes[end + 2] == 5 && bytes[end + 3] == 6,
                "请选择完整的方案 ZIP");
        Map<String, byte[]> files = new HashMap<>();
        int remaining = EXPANDED_LIMIT;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String path = entry.getName();
                check(files.size() < 102 && !files.containsKey(path) && (HEADER.equals(path) || "home.json".equals(path)
                        || path.matches("flows/[a-f0-9]{64}\\.json") || path.matches("(bills|conversions|reports|prints)/[a-zA-Z0-9_.]{1,120}\\.json")), "方案包文件重复、过多或路径无效");
                byte[] file = zip.readNBytes(remaining + 1);
                remaining -= file.length;
                check(remaining >= 0, "方案展开后不能超过12 MiB");
                files.put(path, file);
            }
        }
        check(files.size() == Byte.toUnsignedInt(bytes[end + 10]) && bytes[end + 11] == 0, "方案 ZIP 目录与资源不一致");
        return files;
    }

    private static BizException invalid(Exception cause) {
        return new BizException(ResultEnum.PARAM_ERROR, "无法读取方案包，请使用开发平台发布的原始 ZIP", cause);
    }

    static String hash(String value) {
        return hash(value.getBytes(StandardCharsets.UTF_8));
    }

    static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
