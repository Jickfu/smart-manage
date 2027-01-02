package sm.domain.sys.development.billdesign.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillFormPlugin;
import sm.domain.sys.development.billdesign.contract.MasterDataSpec;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 草稿和发布快照共用格式号。发布版本只表示某一张单据的业务修订次数。 */
@Component
@RequiredArgsConstructor
class BillDefinitionCodec {
    private final JsonMapper json;
    private static final int BILL_VERSION = 2;
    private static final int MASTER_VERSION = 3;

    private record Document(int schemaVersion, BillDefinitionForm definition) {
    }

    static int version(BillDefinitionForm model) {
        check(model.entities() != null && model.entities().stream().allMatch(section -> section != null && section.fields() != null && section.fields().stream().allMatch(java.util.Objects::nonNull)), "设计定义缺少实体或字段");
        if (model.commands() != null && model.commands().stream().anyMatch(command -> command != null && command.extended())) {
            return 11;
        }
        if (model.entities().stream().anyMatch(section -> section.parentEntryId() != null)) {
            return 10;
        }
        if (BillSelectionPlan.extended(model) || BillListFields.usesPropertyFilters(model)
                || model.entities().stream().flatMap(section -> section.fields().stream()).anyMatch(field -> "DATETIME".equals(field.type()))) {
            return model.hasMasterData() ? 9 : 8;
        }
        if (model.rules() != null || model.commands() != null || model.plugins() != null && model.plugins().stream().anyMatch(item -> item != null && (item.entityId() != null || BillFormPlugin.extended(item.event())))) {
            return model.hasMasterData() ? 7 : 6;
        }
        boolean extended = model.numbering() != null || model.attachments() != null || model.dataPolicy() != null || model.sourceLockedFields() != null;
        // 新配置使用独立格式号，避免旧版本编辑器忽略范围或附件约束后覆盖发布。
        return (model.hasMasterData() ? MASTER_VERSION : BILL_VERSION) + (extended ? 2 : 0);
    }

    MasterDataSpec spec(String source) {
        return source == null ? null : json.readValue(source, MasterDataSpec.class);
    }

    String write(BillDefinitionForm model) {
        return json.writeValueAsString(new Document(version(model), model));
    }

    BillDefinitionForm read(String source) {
        var root = json.readTree(source);
        // 初版数据库直接存定义。仅在读取边界认出旧结构，下一次保存统一升级。
        if (root.has("objectKey") && !root.has("schemaVersion")) {
            check(!root.hasNonNull("masterData"), "基础资料须使用带版本号的定义");
            var legacy = json.treeToValue(root, BillDefinitionForm.class);
            check(version(legacy) == BILL_VERSION, "业务设置须使用带版本号的定义");
            return legacy;
        }
        check(root.path("schemaVersion").isInt() && root.path("definition").isObject(), "暂不支持该单据定义格式，请核对平台版本");
        var definition = json.treeToValue(root.get("definition"), BillDefinitionForm.class);
        check(version(definition) == root.path("schemaVersion").intValue(), "暂不支持该单据定义格式，请核对平台版本");
        return definition;
    }
}
