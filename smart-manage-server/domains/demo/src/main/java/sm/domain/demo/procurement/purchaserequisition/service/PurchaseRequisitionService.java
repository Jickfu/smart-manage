package sm.domain.demo.procurement.purchaserequisition.service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.demo.common.BillSnapshotReader;
import sm.domain.demo.procurement.purchaserequisition.converter.PurchaseRequisitionConverter;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionExportForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionListForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSubmitForm;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionCreateNewDataVO;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionDetailVO;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionHomeSummaryVO;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionListVO;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.system.aop.log.BizLog;
import sm.system.bill.BillStatusPolicy;
import sm.system.datascope.DataScope;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.storage.FileStoragePurpose;

/** 采购申请聚合的唯一公开服务。 */
@Service
@RequiredArgsConstructor
public class PurchaseRequisitionService {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private static final Map<String, ListQueryUtil.Field<PurchaseRequisitionEntity>> LIST_FIELDS = Map.of(
            "number", ListQueryUtil.string(PurchaseRequisitionEntity::getNumber, true),
            "subject", ListQueryUtil.string(PurchaseRequisitionEntity::getSubject, true),
            "bizDate", ListQueryUtil.date(PurchaseRequisitionEntity::getBizDate, true),
            "requiredDate", ListQueryUtil.date(PurchaseRequisitionEntity::getRequiredDate, true),
            "billStatus", ListQueryUtil.enumeration(PurchaseRequisitionEntity::getBillStatus, true),
            "createTime", ListQueryUtil.dateTime(PurchaseRequisitionEntity::getCreateTime, true));
    private final CurrentUserContext currentUserContext;
    private final PurchaseRequisitionMapper mapper;
    private final PurchaseRequisitionEntryMapper entryMapper;
    private final PurchaseRequisitionTxService txService;
    private final PurchaseRequisitionConverter converter;
    private final AttachmentGateway attachmentGateway;
    private final PurchaseRequisitionDataScope dataScope;
    private final ExcelWorkbookService excelWorkbookService;
    private final FileArtifactGateway fileArtifactGateway;
    private final OrgReferenceReader orgReferenceReader;
    private final UserReferenceReader userReferenceReader;
    private final BillSnapshotReader snapshotReader;

    private record ExportData(List<PurchaseRequisitionEntity> bills, Map<Long, List<PurchaseRequisitionEntryEntity>> entries,
            Map<Long, OrgReference> organizations, Map<Long, UserReference> applicants) {
    }

    @BizLog("导出采购申请")
    public FileArtifactReference export(PurchaseRequisitionExportForm form) {
        // 只在快照内读取数据，生成文件和访问存储时不再持有数据库连接。
        ExportData data = snapshotReader.read(() -> readExportData(form));
        byte[] content = exportWorkbook(form, data);
        return fileArtifactGateway.create(FileStoragePurpose.DATA_EXPORT_RESULT, exportFileName(form.getLayout()),
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content, Duration.ofHours(24), null);
    }

    private ExportData readExportData(PurchaseRequisitionExportForm form) {
        LambdaQueryWrapper<PurchaseRequisitionEntity> query = buildListQuery(form);
        if (form.getIds() != null && !form.getIds().isEmpty()) {
            query.in(PurchaseRequisitionEntity::getId, form.getIds());
        }
        query.last("LIMIT 10001");
        List<PurchaseRequisitionEntity> entities = mapper.selectList(query);
        if (entities.size() > 10_000) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单次最多导出 10000 条采购申请");
        }
        List<Long> parentIds = entities.stream().map(PurchaseRequisitionEntity::getId).toList();
        Map<Long, List<PurchaseRequisitionEntryEntity>> entriesByParent = new LinkedHashMap<>();
        if (!parentIds.isEmpty()) {
            for (PurchaseRequisitionEntryEntity entry : entryMapper.selectList(
                    new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>().in(PurchaseRequisitionEntryEntity::getParentId, parentIds)
                            .orderByAsc(PurchaseRequisitionEntryEntity::getParentId)
                            .orderByAsc(PurchaseRequisitionEntryEntity::getSort)
                            .orderByAsc(PurchaseRequisitionEntryEntity::getId)
                            .last("LIMIT " + (ExcelWorkbookService.MAX_ROWS + 1)))) {
                entriesByParent.computeIfAbsent(entry.getParentId(), ignored -> new ArrayList<>()).add(entry);
            }
            int entryCount = entriesByParent.values().stream().mapToInt(List::size).sum();
            if (entryCount > ExcelWorkbookService.MAX_ROWS) {
                throw new BizException(ResultEnum.PARAM_ERROR, "采购申请展开明细后超过 Excel 最大 10000 行");
            }
        }
        return new ExportData(entities, entriesByParent,
                orgReferenceReader.findByIds(entities.stream().map(PurchaseRequisitionEntity::getOrgId).distinct().toList()),
                userReferenceReader.findByIds(entities.stream().map(PurchaseRequisitionEntity::getApplicantId).distinct().toList()));
    }

    private byte[] exportWorkbook(PurchaseRequisitionExportForm form, ExportData data) {
        List<String> headers = switch (form.getLayout()) {
            case EXPORT_TEMPLATE -> List.of("编码", "主题", "所属组织编码", "所属组织名称", "申请人工号", "申请人姓名",
                    "业务日期", "需求日期", "单据状态", "申请原因", "物料", "规格", "单位", "数量", "明细需求日期", "明细备注");
            case IMPORT_TEMPLATE -> List.of("分组标识", "业务日期", "主题", "需求日期", "申请原因", "采购明细.物料名称",
                    "采购明细.规格型号", "采购明细.单位", "采购明细.数量", "采购明细.需求日期", "采购明细.备注");
        };
        // 历史单据允许引用已停用或封存的对象，引用缺失时仍按单据顺序报错。
        List<List<?>> rows = new ArrayList<>();
        int group = 0;
        for (PurchaseRequisitionEntity entity : data.bills()) {
            group++;
            OrgReference org = data.organizations().get(entity.getOrgId());
            if (org == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "组织不存在");
            }
            UserReference applicant = data.applicants().get(entity.getApplicantId());
            if (applicant == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
            }
            List<PurchaseRequisitionEntryEntity> entries = data.entries().getOrDefault(entity.getId(), List.of());
            if (entries.isEmpty()) {
                addExportRow(rows, exportRow(entity, null, org, applicant, form.getLayout(), group));
            } else {
                for (PurchaseRequisitionEntryEntity entry : entries) {
                    addExportRow(rows, exportRow(entity, entry, org, applicant, form.getLayout(), group));
                }
            }
        }
        return excelWorkbookService.write("采购申请", headers, rows);
    }

    private String exportFileName(sm.system.excel.DataExportLayout layout) {
        return switch (layout) {
            case EXPORT_TEMPLATE -> "采购申请-完整信息.xlsx";
            case IMPORT_TEMPLATE -> "采购申请-导入模板.xlsx";
        };
    }

    private void addExportRow(List<List<?>> rows, List<?> row) {
        if (rows.size() >= ExcelWorkbookService.MAX_ROWS) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购申请展开明细后超过 Excel 最大 10000 行");
        }
        rows.add(row);
    }

    private List<?> exportRow(PurchaseRequisitionEntity entity, PurchaseRequisitionEntryEntity entry,
            OrgReference org, UserReference applicant, DataExportLayout layout, int group) {
        List<Object> common = new ArrayList<>();
        boolean importing = layout == DataExportLayout.IMPORT_TEMPLATE;
        // 回导列写入字符串单元格保留原文，避免每次导出都为特殊开头的业务内容增加引号。
        UnaryOperator<String> text = importing ? value -> Objects.requireNonNullElse(value, "") : this::safe;
        if (!importing) {
            common.add(safe(entity.getNumber()));
            common.add(safe(entity.getSubject()));
            common.add(safe(org.number()));
            common.add(safe(org.name()));
            common.add(safe(applicant.number()));
            common.add(safe(applicant.name()));
            common.add(entity.getBizDate());
            common.add(entity.getRequiredDate() == null ? "" : entity.getRequiredDate());
            common.add(entity.getBillStatus());
        } else {
            // 分组仅在本文件内有效，导入时由当前登录人和组织重新生成单据身份。
            common.add(Integer.toString(group));
            common.add(entity.getBizDate().toString());
            common.add(text.apply(entity.getSubject()));
            common.add(Objects.toString(entity.getRequiredDate(), ""));
        }
        // numeric(19,6) 超过 Excel 数值精度，两种布局都按十进制文本写入。
        common.add(text.apply(entity.getReason()));
        if (entry == null) {
            common.addAll(java.util.Collections.nCopies(6, ""));
        } else {
            common.add(text.apply(entry.getMaterialName()));
            common.add(text.apply(entry.getSpecification()));
            common.add(text.apply(entry.getUnit()));
            common.add(entry.getQuantity().toPlainString());
            common.add(importing ? Objects.toString(entry.getRequiredDate(), "") : entry.getRequiredDate());
            common.add(text.apply(entry.getRemark()));
        }
        return common;
    }

    private String safe(String value) {
        return excelWorkbookService.safeText(value == null ? "" : value);
    }

    public PageData<PurchaseRequisitionListVO> listPage(PurchaseRequisitionListForm form) {
        LambdaQueryWrapper<PurchaseRequisitionEntity> queryWrapper = buildListQuery(form);
        Page<PurchaseRequisitionEntity> page = mapper.selectPage(
                new Page<>(form.getPageNum(), form.getPageSize()), queryWrapper);
        List<PurchaseRequisitionListVO> records = page.getRecords().stream().map(converter::toListVO).toList();
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(), records);
    }

    private LambdaQueryWrapper<PurchaseRequisitionEntity> buildListQuery(PurchaseRequisitionListForm form) {
        LambdaQueryWrapper<PurchaseRequisitionEntity> queryWrapper = new LambdaQueryWrapper<>();
        if (form.getKeyword() != null && !form.getKeyword().isBlank()) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().trim());
            queryWrapper.and(condition -> condition.like(PurchaseRequisitionEntity::getNumber, keyword)
                    .or().like(PurchaseRequisitionEntity::getSubject, keyword));
        }
        queryWrapper.eq(form.getBillStatus() != null && !form.getBillStatus().isBlank(),
                PurchaseRequisitionEntity::getBillStatus, form.getBillStatus());
        dataScope.apply(queryWrapper, PurchaseRequisitionResourceRegistration.ACTION_VIEW);
        ListQueryUtil.apply(queryWrapper, form, LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            queryWrapper.orderByDesc(PurchaseRequisitionEntity::getCreateTime);
        }
        if (!ListQueryUtil.isSortedBy(form, "id")) {
            queryWrapper.orderByDesc(PurchaseRequisitionEntity::getId);
        }
        return queryWrapper;
    }

    public PurchaseRequisitionDetailVO detail(Long id) {
        return snapshotReader.read(() -> readDetail(id));
    }

    private PurchaseRequisitionDetailVO readDetail(Long id) {
        PurchaseRequisitionEntity entity = requireEntity(id);
        dataScope.requireAllowed(entity, PurchaseRequisitionResourceRegistration.ACTION_VIEW);
        PurchaseRequisitionDetailVO detailVO = converter.toDetailVO(entity);
        // 明细查询属于聚合组装，不放入仅承担纯字段映射的 Converter。
        detailVO.setEntries(entryMapper.selectList(new LambdaQueryWrapper<PurchaseRequisitionEntryEntity>()
                .eq(PurchaseRequisitionEntryEntity::getParentId, id)
                .orderByAsc(PurchaseRequisitionEntryEntity::getSort)
                .orderByAsc(PurchaseRequisitionEntryEntity::getId))
                .stream().map(converter::toEntryVO).toList());
        detailVO.setAttachments(attachmentGateway.listByBiz(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE,
                String.valueOf(id)));
        return detailVO;
    }

    public PurchaseRequisitionCreateNewDataVO createNewData() {
        PurchaseRequisitionCreateNewDataVO createNewDataVO = new PurchaseRequisitionCreateNewDataVO();
        createNewDataVO.setOrgId(currentUserContext.getOrgId());
        createNewDataVO.setApplicantId(currentUserContext.getUserId());
        createNewDataVO.setBizDate(LocalDate.now());
        return createNewDataVO;
    }

    /** 首页只查询当前用户 VIEW 数据范围内的轻量统计与最近记录。 */
    public PurchaseRequisitionHomeSummaryVO homeSummary() {
        // 两次查询共享只读快照，避免并发提交使统计和最近单据展示不同状态。
        return snapshotReader.read(this::readHomeSummary);
    }

    private PurchaseRequisitionHomeSummaryVO readHomeSummary() {
        DataScope viewScope = dataScope.resolve(PurchaseRequisitionResourceRegistration.ACTION_VIEW);
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        for (var status : BILL_STATUS_POLICY.definitions()) {
            statusCounts.put(status.value(), 0L);
        }
        for (Map<String, Object> row : mapper.selectStatusCounts(viewScope)) {
            String statusValue = (String) row.get("billStatus");
            BILL_STATUS_POLICY.requireKnown(statusValue);
            statusCounts.put(statusValue, ((Number) row.get("total")).longValue());
        }
        LambdaQueryWrapper<PurchaseRequisitionEntity> recentQuery = new LambdaQueryWrapper<>();
        dataScope.apply(recentQuery, viewScope);
        recentQuery.orderByDesc(PurchaseRequisitionEntity::getCreateTime)
                .orderByDesc(PurchaseRequisitionEntity::getId).last("LIMIT 5");
        PurchaseRequisitionHomeSummaryVO summary = new PurchaseRequisitionHomeSummaryVO();
        summary.setStatusCounts(statusCounts);
        summary.setRecent(mapper.selectList(recentQuery).stream().map(converter::toListVO).toList());
        return summary;
    }

    @BizLog("保存采购申请")
    public Long save(PurchaseRequisitionSaveForm form) {
        return txService.save(form);
    }

    @BizLog("提交采购申请")
    public Long submit(PurchaseRequisitionSubmitForm form) {
        return txService.submit(form);
    }

    @BizLog("删除采购申请")
    public void deleteById(Long id, Integer version) {
        txService.deleteById(id, version);
    }

    private PurchaseRequisitionEntity requireEntity(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "采购申请ID不能为空");
        }
        PurchaseRequisitionEntity entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "采购申请不存在");
        }
        return entity;
    }

}
