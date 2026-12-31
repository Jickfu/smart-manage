package sm.domain.sys.development.billexchange.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Existing;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Input;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Purpose;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Query;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billexchange.contract.CodeBillExchange;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billexchange.service.ExchangeTemplate.require;

/** 代码模块明确登记交换能力后，仍由原业务对象提供者核对每笔读取、草稿和试算。 */
final class CodeExchangeSession implements BillExchangeGateway.Session {
    private final BillObjectGateway gateway;
    private final CodeBillExchange provider;
    private final BillDescriptor definition;

    CodeExchangeSession(CodeBillExchange provider, BillObjectGateway gateway, int version, Purpose purpose) {
        this.gateway = gateway;
        this.provider = provider;
        switch (purpose) {
            case COLUMNS -> provider.requireTemplateColumns();
            case IMPORT, RECEIPT -> provider.requireImport();
            case EXPORT -> provider.requireExport();
        }
        var operation = purpose == Purpose.EXPORT || purpose == Purpose.COLUMNS ? BillDescriptor.Operation.READ : BillDescriptor.Operation.CREATE_DRAFT;
        this.definition = purpose == Purpose.RECEIPT
                ? gateway.currentDefinition(provider.objectKey(), operation)
                : gateway.authorizedDefinition(provider.objectKey(), version, operation);
        require("CODE".equals(definition.definitionSource()), "请核对代码单据的业务键");
    }

    @Override
    public BillDescriptor definition() {
        return definition;
    }

    @Override
    public boolean automaticNumber() {
        return true;
    }

    @Override
    public BillFieldAccess fields() {
        return BillFieldAccess.UNRESTRICTED;
    }

    @Override
    public List<BillExchangeGateway.Record> export(Query query, Set<String> selected, int limit) {
        require((query.keyword() == null || query.keyword().isBlank()) && query.treeNodeId() == null
                && (query.filters() == null || query.filters().isBlank() || "[]".equals(query.filters()))
                && (query.sortField() == null || query.sortField().isBlank()), "该业务页面的筛选条件不支持通用导出，请选中要导出的单据");
        var records = provider.exportDocuments(query.ids(), limit);
        require(records.size() <= limit, "单次导出超过上限，请勾选部分单据");
        if (query.ids() != null) {
            var requested = new java.util.HashSet<>(query.ids());
            require(records.size() == requested.size() && records.stream().allMatch(item -> requested.contains(item.header().id())),
                    "勾选单据已变化或不可见，请刷新列表");
        }
        return records.stream().map(document -> new BillExchangeGateway.Record(document, null, null)).toList();
    }

    @Override
    public BillExchangeGateway.Preview preview(Input input) {
        return new BillExchangeGateway.Preview(Map.of(), gateway.prepareDraft(definition.objectKey(), definition.version(), input.data()).skipped());
    }

    @Override
    public long create(Input input) {
        return gateway.createDraft(definition.objectKey(), definition.version(), input.data());
    }

    @Override
    public Map<String, String> references(String fieldId, Set<String> numbers) {
        throw new BizException(ResultEnum.PARAM_ERROR, "代码单据尚未开放按编码导入引用");
    }

    @Override
    public Map<String, Existing> existing(Set<String> numbers) {
        throw new BizException(ResultEnum.PARAM_ERROR, "代码单据不支持资料初始化");
    }
}
