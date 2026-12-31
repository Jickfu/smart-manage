package sm.domain.sys.development.billdesign.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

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
        return model.hasMasterData() ? MASTER_VERSION : BILL_VERSION;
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
            return json.treeToValue(root, BillDefinitionForm.class);
        }
        int version = root.path("definition").hasNonNull("masterData") ? MASTER_VERSION : BILL_VERSION;
        check(root.path("schemaVersion").isInt() && root.path("schemaVersion").intValue() == version && root.path("definition").isObject(), "暂不支持该单据定义格式，请核对平台版本");
        return json.treeToValue(root.get("definition"), BillDefinitionForm.class);
    }
}
