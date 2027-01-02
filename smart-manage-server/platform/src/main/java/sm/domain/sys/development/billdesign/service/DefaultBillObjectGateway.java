package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import cn.dev33.satoken.exception.NotPermissionException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillConstantQuery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillDraftEditor;
import sm.domain.sys.development.billdesign.contract.BillDraftReceipt;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillPreparation;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.CodeBillOperations;
import sm.domain.sys.development.billdesign.contract.CodeBillPreparation;
import sm.domain.sys.development.billdesign.contract.CodeBillRowReceipt;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;
import static sm.domain.sys.development.billdesign.service.BillChecks.requireContext;

/**
 * 只参与上层业务事务。代码单据由原模块核验功能权限和数据范围，发布单据按工作台相同的授权入口锁定版本。
 * 不能把设计器权限、调用方传入的组织或之前查询到的摘要作为本次命令的授权依据。
 */
@Component
@RequiredArgsConstructor
class DefaultBillObjectGateway implements BillObjectGateway, BillDraftEditor {
    private final CodeBillCatalog codeBills;
    private final BillDesignMapper mapper;
    private final CurrentUserContext user;
    private final BillRuntimeReader reader;
    private final MetadataBillOperations metadata;
    private final BillObjectCatalogService catalog;

    @Override
    public BillDescriptor describeCodeBill(String objectKey) {
        var descriptor = catalog.describe(objectKey);
        check("CODE".equals(descriptor.definitionSource()) && descriptor.masterData() == null, "所需代码单据未装配：" + objectKey);
        return descriptor;
    }

    @Override
    public BillDescriptor lockDefinition(String key, int version) {
        // 规则依赖属于受管理员身份保护的目录能力，其他业务操作仍分别由原单据鉴权。
        return catalog.lockDefinition(key, version);
    }

    @Override
    public BillDescriptor lockTargetDefinition(String sourceKey, String targetKey, int version) {
        var descriptor = catalog.lockDefinition(targetKey, version);
        if (!BillObjectDefinitions.sameApplication(sourceKey, targetKey) && "METADATA".equals(descriptor.definitionSource())) {
            check(Integer.valueOf(version).equals(mapper.lockPublishedVersion(targetKey)), "跨应用转换的目标应用尚未上线：" + targetKey);
        }
        return descriptor;
    }

    @Override
    public BillDescriptor authorizedDefinition(String key, int version, BillDescriptor.Operation operation) {
        requireContext(key, version);
        return definition(key, version, operation);
    }

    @Override
    public BillDescriptor currentDefinition(String key, BillDescriptor.Operation operation) {
        requireContext(key);
        return definition(key, null, operation);
    }

    private BillRuntimeReader.Access bill(String key, Integer version, String action) {
        var access = version == null ? reader.access(key, null, action) : reader.request(key, version, action);
        check(!access.model().hasMasterData(), "基础资料仅作为引用提供方，不能执行单据命令");
        return access;
    }

    private BillDescriptor definition(String key, Integer version, BillDescriptor.Operation operation) {
        check(operation == BillDescriptor.Operation.READ || operation == BillDescriptor.Operation.CREATE_DRAFT, "请选择读取或创建草稿操作");
        if (codeBills.contains(key)) {
            var descriptor = codeDefinition(key, version);
            try {
                codeBills.operations(key).requireAccess(operation);
            } catch (NotPermissionException denied) {
                // 多条候选规则可能涉及不同代码单据，单个提供方拒绝授权时由业务层按对象过滤。
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权执行此单据操作");
            }
            return descriptor;
        }
        var access = bill(key, version, operation == BillDescriptor.Operation.READ ? "detail" : "save");
        if (operation == BillDescriptor.Operation.CREATE_DRAFT) {
            metadata.requireCreate(access);
        }
        return BillDescriptors.published(access.model(), access.version());
    }

    @Override
    public BillPage query(String key, int version, BillQuery query) {
        requireContext(key, version);
        check(query != null && query.pageNum() > 0 && query.pageSize() > 0 && query.pageSize() <= 100, "请核对单据查询页码和每页数量");
        check(query.number() == null || !query.number().isBlank() && query.number().length() <= 255, "请填写完整的单据编号");
        if (codeBills.contains(key)) {
            return code(key, version).query(query);
        }
        return metadata.query(bill(key, version, "listPage"), query);
    }

    @Override
    public Header authorizedHeader(String key, int version, long id) {
        requireContext(key, version);
        check(id > 0, "请提供有效的单据标识");
        if (codeBills.contains(key)) {
            // 代码提供方读取契约限定当前组织，不接受请求方传入的单据归属。
            var document = readCode(key, version, id);
            return new Header(document.header(), user.getOrgId());
        }
        return metadata.header(bill(key, version, "detail"), id);
    }

    @Override
    public BillLookup lookup(String key, Set<Long> ids) {
        requireContext(key);
        check(ids != null && ids.stream().allMatch(id -> id != null && id > 0), "请提供有效的联查单据标识");
        if (!codeBills.contains(key)) {
            return metadata.lookup(bill(key, null, "detail"), ids);
        }
        var descriptor = currentDefinition(key, BillDescriptor.Operation.READ);
        try {
            var readable = descriptor.entries().stream().collect(Collectors.toMap(BillDescriptor.Entry::id,
                    entry -> entry.fields().stream().map(BillDescriptor.Field::id).collect(Collectors.toSet())));
            return new BillLookup(descriptor.name(), ids.isEmpty() ? Map.of() : codeBills.operations(key).lookup(ids), readable);
        } catch (NotPermissionException denied) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权读取此单据");
        }
    }

    @Override
    public BillDocument read(String key, int version, long id) {
        return read(key, version, id, false);
    }

    @Override
    public BillDocument lockSource(String key, int version, long id) {
        return read(key, version, id, true);
    }

    private BillDocument read(String key, int version, long id, boolean lockSource) {
        requireContext(key, version);
        check(id > 0, "请提供有效的单据标识");
        if (codeBills.contains(key)) {
            return readCode(key, version, id);
        }
        return metadata.read(bill(key, version, "detail"), id, lockSource);
    }

    private BillDocument readCode(String key, int version, long id) {
        try {
            return code(key, version).read(id);
        } catch (NotPermissionException denied) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权读取此单据");
        }
    }

    @Override
    public BillReferencePage constantPage(String key, int version, String scope, String fieldId, BillConstantQuery query) {
        requireContext(key, version);
        check(query != null && query.pageNum() > 0 && query.pageSize() > 0 && query.pageSize() <= 100, "请核对常量查询页码和每页数量");
        check(!codeBills.contains(key), "代码单据未开放基础资料常量选择");
        return metadata.constantPage(bill(key, version, "save"), scope, fieldId, query);
    }

    @Override
    public BillPreparation prepareDraft(String key, int version, BillDraft draft) {
        requireDraft(key, version, draft);
        if (codeBills.contains(key)) {
            var provider = codeTarget(key, version, draft);
            check(provider instanceof CodeBillPreparation, "该单据未开放草稿准备");
            return ((CodeBillPreparation) provider).prepareDraft(draft);
        }
        return metadata.prepareDraft(metadataTarget(key, version, draft), draft);
    }

    @Override
    public long createDraft(String key, int version, BillDraft draft) {
        requireDraft(key, version, draft);
        if (codeBills.contains(key)) {
            return codeTarget(key, version, draft).createDraft(draft);
        }
        return metadata.createDraft(metadataTarget(key, version, draft), draft);
    }

    @Override
    public BillDraftReceipt createDraftWithReceipt(String key, int version, BillDraft draft, Map<String, List<String>> rowKeys) {
        requireDraft(key, version, draft);
        check(rowKeys != null, "请提供分录临时行标识");
        if (codeBills.contains(key)) {
            var descriptor = codeDefinition(key, version);
            check(descriptor.supportsPushReceipt(), "代码单据未开放分录写入回执");
            checkWritable(descriptor, draft);
            var provider = codeBills.operations(key);
            if (provider instanceof CodeBillRowReceipt rows) {
                check(rowKeys.keySet().equals(draft.entries().keySet()), "分录行标识与输入分录不符");
                rowKeys.forEach((section, keys) -> check(keys != null && keys.size() == draft.entries().get(section).size()
                        && keys.stream().allMatch(item -> item != null && !item.isBlank()) && keys.stream().distinct().count() == keys.size(), "每条分录须有唯一的临时行标识"));
                var receipt = rows.createDraftWithReceipt(draft, rowKeys);
                requireReceipt(rowKeys, receipt);
                return receipt;
            }
            check(rowKeys.isEmpty(), "单头单据不接受分录行标识");
            return new BillDraftReceipt(provider.createDraft(draft), Map.of());
        }
        return metadata.createDraftWithReceipt(metadataTarget(key, version, draft), draft, rowKeys);
    }

    private static void requireReceipt(Map<String, List<String>> rowKeys, BillDraftReceipt receipt) {
        check(receipt != null && receipt.id() > 0 && receipt.rowIds().keySet().equals(rowKeys.keySet()), "代码单据未提供完整的分录写入回执");
        // 关联保护以持久行 ID 识别整单明细。临时键只在所属分录内唯一。
        Set<Long> persisted = new HashSet<>();
        for (var section : receipt.rowIds().entrySet()) {
            var ids = section.getValue();
            check(ids.keySet().equals(Set.copyOf(rowKeys.get(section.getKey()))), "代码单据明细回执缺失或不匹配");
            for (long id : ids.values()) {
                check(id > 0 && persisted.add(id), "代码单据明细回执中的行 ID 无效或重复");
            }
        }
    }

    private void requireDraft(String key, int version, BillDraft draft) {
        requireContext(key, version);
        check(draft != null && draft.bizDate() != null && draft.bizDate().getYear() > 0 && draft.bizDate().getYear() <= 9999, "请填写正确的业务日期");
        var actor = BillWorkflowIdentity.current();
        check(draft.expectedOrgId() == (actor == null ? user.getOrgId() : actor.orgId()), "当前组织已切换，请重新打开单据");
    }

    private CodeBillOperations codeTarget(String key, int version, BillDraft draft) {
        var descriptor = codeDefinition(key, version);
        var provider = codeBills.operations(key);
        checkWritable(descriptor, draft);
        return provider;
    }

    private BillRuntimeReader.Access metadataTarget(String key, int version, BillDraft draft) {
        var access = bill(key, version, "save");
        checkWritable(BillDescriptors.published(access.model(), access.version()), draft);
        return access;
    }

    private CodeBillOperations code(String key, int version) {
        codeDefinition(key, version);
        return codeBills.operations(key);
    }

    private BillDescriptor codeDefinition(String key, Integer version) {
        // 交互提供方只能按登录会话授权，审批代理尚未具备对应的身份契约。
        BillWorkflowIdentity.requireInteractive();
        var descriptor = codeBills.find(key).orElseThrow();
        current(version == null || descriptor.version() == version);
        check(mapper.codeAvailable(key), "代码单据所在应用不可用或与已发布对象冲突");
        return descriptor;
    }

    private static void checkWritable(BillDescriptor descriptor, BillDraft draft) {
        validateFields(descriptor.fields(), List.of(draft.values()));
        var sections = descriptor.entries().stream().collect(Collectors.toMap(BillDescriptor.Entry::key, BillDescriptor.Entry::fields));
        draft.entries().forEach((key, rows) -> {
            check(sections.containsKey(key), "草稿包含未声明的分录：" + key);
            validateFields(sections.get(key), rows);
        });
    }

    private static void validateFields(List<BillDescriptor.Field> fields, List<Map<String, Object>> rows) {
        Set<String> writable = fields.stream().filter(BillDescriptor.Field::writable).map(BillDescriptor.Field::key).collect(Collectors.toSet());
        for (var row : rows) {
            for (String key : row.keySet()) {
                check(writable.contains(key), "草稿字段不存在或由目标单据维护：" + key);
            }
        }
    }

    @Override
    public BillDraftEditor.Preview prepareAmend(BillDraftEditor.Change change) {
        return metadata.prepareAmend(editAccess(change), change);
    }

    @Override
    public BillDraftReceipt amend(BillDraftEditor.Change change) {
        return metadata.amend(editAccess(change), change);
    }

    private BillRuntimeReader.Access editAccess(BillDraftEditor.Change change) {
        requireContext(change.objectKey(), change.definitionVersion());
        check(!codeBills.contains(change.objectKey()), "代码单据未开放分录追加");
        var access = bill(change.objectKey(), change.definitionVersion(), "save");
        check(access.orgId() == change.orgId() && access.permissions().contains("detail"), "无权访问目标单据");
        return access;
    }
}
