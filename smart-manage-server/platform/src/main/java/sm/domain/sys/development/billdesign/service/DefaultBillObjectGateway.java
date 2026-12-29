package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.CodeBillOperations;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

/**
 * 只参与上层业务事务。代码单据由原模块核验功能权限和数据范围，发布单据按工作台相同的授权入口锁定版本。
 * 不能把设计器权限、调用方传入的组织或之前查询到的摘要作为本次命令的授权依据。
 */
@Component
@RequiredArgsConstructor
class DefaultBillObjectGateway implements BillObjectGateway {
    private final CodeBillCatalog codeBills;
    private final BillDesignMapper mapper;
    private final CurrentUserContext user;
    private final BillRuntimeReader reader;
    private final MetadataBillOperations metadata;

    @Override
    public BillPage query(String key, int version, BillQuery query) {
        requireContext(key, version);
        check(query != null && query.pageNum() > 0 && query.pageSize() > 0 && query.pageSize() <= 100, "请核对单据查询页码和每页数量");
        check(query.number() == null || !query.number().isBlank() && query.number().length() <= 255, "请填写完整的单据编号");
        if (codeBills.contains(key)) {
            return code(key, version).query(query);
        }
        return metadata.query(reader.request(key, version, "listPage"), query);
    }

    @Override
    public BillDocument read(String key, int version, long id) {
        requireContext(key, version);
        check(id > 0, "请提供有效的单据标识");
        if (codeBills.contains(key)) {
            return code(key, version).read(id);
        }
        return metadata.read(reader.request(key, version, "detail"), id);
    }

    @Override
    public long createDraft(String key, int version, BillDraft draft) {
        requireContext(key, version);
        check(draft != null && draft.bizDate() != null && draft.bizDate().getYear() > 0 && draft.bizDate().getYear() <= 9999, "请填写正确的业务日期");
        check(draft.expectedOrgId() == user.getOrgId(), "当前组织已切换，请重新打开单据");
        if (codeBills.contains(key)) {
            var provider = code(key, version);
            checkWritable(codeBills.find(key).orElseThrow(), draft);
            return provider.createDraft(draft);
        }
        var access = reader.request(key, version, "save");
        checkWritable(BillDescriptors.published(access.model(), access.version()), draft);
        return metadata.createDraft(access, draft);
    }

    private static void requireContext(String key, int version) {
        // 查询也持有发布版本的共享锁，PostgreSQL 只读事务不能承担此操作。
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("业务对象操作须在调用方的可写事务中执行");
        }
        check(key != null && !key.isBlank() && version > 0, "请提供对象键与定义版本");
    }

    private CodeBillOperations code(String key, int version) {
        current(codeBills.find(key).orElseThrow().version() == version);
        check(mapper.codeAvailable(key), "代码单据所在应用不可用或与已发布对象冲突");
        return codeBills.operations(key);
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
}
