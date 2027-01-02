package sm.domain.demo.procurement.purchaserequisition.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Validator;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionPermission;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillDraftReceipt;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillPreparation;
import sm.domain.sys.development.billdesign.contract.BillProjection;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.CodeBillProjection;
import sm.domain.sys.development.billdesign.contract.CodeBillRowReceipt;
import sm.domain.sys.development.billexchange.contract.CodeBillExchange;
import sm.system.bill.BillStatusPolicy;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.demo.procurement.purchaserequisition.converter.PurchaseRequisitionConverter.headerValues;
import static sm.domain.demo.procurement.purchaserequisition.service.PurchaseRequisitionResourceRegistration.ACTION_SAVE;
import static sm.domain.demo.procurement.purchaserequisition.service.PurchaseRequisitionResourceRegistration.ACTION_VIEW;

/** 采购申请只向交互调用开放查询、整单读取和草稿生成，授权与原生单据一致。 */
@Component
@RequiredArgsConstructor
class PurchaseRequisitionBillProvider implements CodeBillRowReceipt, CodeBillExchange, CodeBillProjection {
    private static final String ITEMS = "items";
    private static final BillStatusPolicy STATUS = BillStatusPolicy.standard();
    private final PurchaseRequisitionMapper mapper;
    private final PurchaseRequisitionEntryMapper entries;
    private final PurchaseRequisitionDataScope scope;
    private final CurrentUserContext user;
    private final PurchaseRequisitionWriter writer;
    private final Validator validator;

    @Override
    public String objectKey() {
        return PurchaseRequisitionResourceRegistration.RESOURCE_TYPE;
    }

    @Override
    public void requireImport() {
        StpUtil.checkPermission(PurchaseRequisitionPermission.IMPORT);
    }

    @Override
    public void requireExport() {
        // 采购列表允许按分录筛选，沿用本模块的过滤、范围和历史档案回显。
        throw new BizException(ResultEnum.PERMISSION_ERROR, "请从采购申请列表导出");
    }

    @Override
    public Class<?> type() {
        return PurchaseRequisitionEntity.class;
    }

    @Override
    public void requireAccess(BillDescriptor.Operation operation) {
        requireList();
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("采购单据读取和写入需要可写事务");
        }
        StpUtil.checkPermission(PurchaseRequisitionPermission.DETAIL);
        if (operation == BillDescriptor.Operation.CREATE_DRAFT) {
            StpUtil.checkPermission(PurchaseRequisitionPermission.SAVE);
            var own = new PurchaseRequisitionEntity();
            own.setOrgId(user.getOrgId());
            own.setApplicantId(user.getUserId());
            scope.requireAllowed(own, ACTION_SAVE);
            scope.requireAllowed(own, ACTION_VIEW);
        } else if (operation != BillDescriptor.Operation.READ) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请按读取或新增草稿核对采购申请权限");
        }
    }

    private static void requireList() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("采购申请操作必须参与调用方事务");
        }
        StpUtil.checkPermission(PurchaseRequisitionPermission.LIST);
    }

    private LambdaQueryWrapper<PurchaseRequisitionEntity> visible() {
        var query = new LambdaQueryWrapper<PurchaseRequisitionEntity>().eq(PurchaseRequisitionEntity::getOrgId, user.getOrgId());
        scope.apply(query, ACTION_VIEW);
        return query;
    }

    @Override
    public BillPage query(BillQuery query) {
        requireList();
        var page = mapper.selectPage(Page.of(query.pageNum(), query.pageSize()), visible()
                .select(PurchaseRequisitionEntity::getId, PurchaseRequisitionEntity::getVersion, PurchaseRequisitionEntity::getNumber,
                        PurchaseRequisitionEntity::getBizDate, PurchaseRequisitionEntity::getBillStatus)
                .eq(query.number() != null, PurchaseRequisitionEntity::getNumber, query.number())
                .orderByDesc(PurchaseRequisitionEntity::getId));
        return new BillPage(page.getTotal(), page.getRecords().stream().map(PurchaseRequisitionBillProvider::header).toList());
    }

    @Override
    public Map<Long, BillLookup.Item> lookup(Set<Long> ids) {
        requireAccess(BillDescriptor.Operation.READ);
        if (ids.isEmpty()) {
            return Map.of();
        }
        var writable = StpUtil.hasPermission(PurchaseRequisitionPermission.SAVE) ? scope.resolve(ACTION_SAVE) : null;
        return mapper.selectList(visible().in(PurchaseRequisitionEntity::getId, ids)
                .select(PurchaseRequisitionEntity::getId, PurchaseRequisitionEntity::getNumber, PurchaseRequisitionEntity::getBillStatus,
                        PurchaseRequisitionEntity::getOrgId, PurchaseRequisitionEntity::getApplicantId))
                .stream().collect(Collectors.toUnmodifiableMap(PurchaseRequisitionEntity::getId, item -> new BillLookup.Item(item.getNumber(),
                        writable != null && scope.allows(item, writable) && STATUS.isEditable(item.getBillStatus()), item.getBillStatus())));
    }

    @Override
    public BillDocument read(long id) {
        requireAccess(BillDescriptor.Operation.READ);
        // 原生编辑与删除均先锁定聚合根，持有共享锁后读取有序明细，保证版本与行身份来自同一份快照。
        var bill = mapper.selectOne(visible().eq(PurchaseRequisitionEntity::getId, id).last("FOR SHARE"));
        if (bill == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "采购申请不存在或不可见");
        }
        var detail = entries.selectList(new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>()
                .eq(PurchaseRequisitionEntryEntity::getParentId, id)
                .orderByAsc(PurchaseRequisitionEntryEntity::getSort)
                .orderByAsc(PurchaseRequisitionEntryEntity::getId)).stream()
                .map(line -> new BillDocument.Row(line.getId(), data(line))).toList();
        return new BillDocument(header(bill), new BillDocument.Data(headerValues(bill), Map.of()), Map.of(ITEMS, detail));
    }

    /** 列表和分录分两次批量取数。同一可见性条件用于筛选和读取，未授权单据不参与汇总。 */
    @Override
    public List<BillDocument> project(BillProjection.Range range) {
        requireAccess(BillDescriptor.Operation.READ);
        if (range.printing()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "采购申请未开放单据打印");
        }
        var headers = mapper.selectList(visible()
                .between(PurchaseRequisitionEntity::getBizDate, range.start(), range.end())
                .in(!range.statuses().isEmpty(), PurchaseRequisitionEntity::getBillStatus, range.statuses())
                .orderByDesc(PurchaseRequisitionEntity::getBizDate, PurchaseRequisitionEntity::getId)
                .last("LIMIT " + (BillProjection.LIMIT + 1)));
        if (headers.isEmpty()) {
            return List.of();
        }
        if (headers.size() > BillProjection.LIMIT) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购申请过多，请缩小日期范围");
        }
        var ids = headers.stream().map(PurchaseRequisitionEntity::getId).toList();
        var rows = entries.selectList(new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>()
                .in(PurchaseRequisitionEntryEntity::getParentId, ids)
                .orderByAsc(PurchaseRequisitionEntryEntity::getSort, PurchaseRequisitionEntryEntity::getId)
                .last("LIMIT " + (BillProjection.LIMIT + 1)));
        if (rows.size() > BillProjection.LIMIT) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购申请明细过多，请缩小日期范围");
        }
        var details = new LinkedHashMap<Long, List<BillDocument.Row>>();
        for (var row : rows) {
            details.computeIfAbsent(row.getParentId(), ignored -> new java.util.ArrayList<>()).add(new BillDocument.Row(row.getId(), data(row)));
        }
        return headers.stream().map(bill -> new BillDocument(header(bill), new BillDocument.Data(headerValues(bill), Map.of()),
                Map.of(ITEMS, details.getOrDefault(bill.getId(), List.of())))).toList();
    }

    private static BillPage.Item header(PurchaseRequisitionEntity bill) {
        return new BillPage.Item(bill.getId(), bill.getVersion(), bill.getNumber(), bill.getBizDate(), bill.getBillStatus());
    }

    private static BillDocument.Data data(PurchaseRequisitionEntryEntity entry) {
        var values = new LinkedHashMap<String, Object>();
        values.put("materialName", entry.getMaterialName());
        values.put("specification", entry.getSpecification());
        values.put("unit", entry.getUnit());
        values.put("quantity", entry.getQuantity().toPlainString());
        values.put("requiredDate", Objects.toString(entry.getRequiredDate(), null));
        values.put("remark", entry.getRemark());
        return new BillDocument.Data(values, Map.of());
    }

    @Override
    public BillPreparation prepareDraft(BillDraft draft) {
        var form = form(draft);
        var bill = writer.prepare(form, ACTION_SAVE);
        var detail = form.getEntries().stream().map(PurchaseRequisitionWriter::entry).map(PurchaseRequisitionBillProvider::data).toList();
        return new BillPreparation(new BillDocument.Data(headerValues(bill), Map.of()), Map.of(ITEMS, detail), List.of());
    }

    @Override
    public long createDraft(BillDraft draft) {
        return writer.createDraft(form(draft)).bill().getId();
    }

    @Override
    public BillDraftReceipt createDraftWithReceipt(BillDraft draft, Map<String, List<String>> rowKeys) {
        var form = form(draft);
        var keys = rowKeys.get(ITEMS);
        if (keys == null || keys.size() != form.getEntries().size() || keys.stream().distinct().count() != keys.size()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购明细临时行标识缺失或重复");
        }
        var result = writer.createDraft(form);
        var ids = new LinkedHashMap<String, Long>();
        // Writer 按输入顺序逐行收集生成的 ID，不按物料内容或重查顺序猜测对应关系。
        for (int index = 0; index < keys.size(); index++) {
            ids.put(keys.get(index), result.rowIds().get(index));
        }
        return new BillDraftReceipt(result.bill().getId(), Map.of(ITEMS, ids));
    }

    private PurchaseRequisitionSaveForm form(BillDraft draft) {
        requireAccess(BillDescriptor.Operation.CREATE_DRAFT);
        var form = new PurchaseRequisitionSaveForm();
        form.setExpectedOrgId(draft.expectedOrgId());
        form.setBizDate(draft.bizDate());
        form.setSubject(text(draft.values(), "subject"));
        form.setRequiredDate(date(draft.values()));
        form.setReason(text(draft.values(), "reason"));
        form.setEntries(draft.entries().getOrDefault(ITEMS, List.of()).stream().map(PurchaseRequisitionBillProvider::line).toList());
        var errors = validator.validate(form);
        if (!errors.isEmpty()) {
            var error = errors.iterator().next();
            throw new BizException(ResultEnum.PARAM_ERROR, "采购申请 " + error.getPropertyPath() + " " + error.getMessage());
        }
        return form;
    }

    private static PurchaseRequisitionEntryForm line(Map<String, Object> values) {
        var item = new PurchaseRequisitionEntryForm();
        item.setMaterialName(text(values, "materialName"));
        item.setSpecification(text(values, "specification"));
        item.setUnit(text(values, "unit"));
        item.setRequiredDate(date(values));
        item.setRemark(text(values, "remark"));
        String quantity = text(values, "quantity");
        if (quantity != null) {
            if (!quantity.matches("[0-9]{1,13}(?:\\.[0-9]{1,6})?")) {
                throw new BizException(ResultEnum.PARAM_ERROR, "采购数量最多13位整数和6位小数");
            }
            item.setQuantity(new BigDecimal(quantity));
        }
        return item;
    }

    private static LocalDate date(Map<String, Object> values) {
        var raw = text(values, "requiredDate");
        try {
            return raw == null ? null : LocalDate.parse(raw);
        } catch (DateTimeParseException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购需求日期格式不正确");
        }
    }

    private static String text(Map<String, Object> values, String key) {
        var value = values.get(key);
        if (value == null || value instanceof String) {
            return (String) value;
        }
        throw new BizException(ResultEnum.PARAM_ERROR, "采购申请字段类型错误：" + key);
    }
}
