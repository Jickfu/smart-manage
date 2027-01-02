package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillProjection;
import sm.domain.sys.development.billdesign.contract.CodeBillProjection;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 以列表可见的单头作为唯一入口。明细和父子关系按实体分别批量读取，不在列表联表结果上累计金额。 */
@Component
@RequiredArgsConstructor
class DefaultBillProjection implements BillProjection {
    private final BillRuntimeReader reader;
    private final BillObjectReferences references;
    private final BillExchangeRecords records;
    private final BillObjectGateway gateway;
    private final CodeBillCatalog codes;
    private final JdbcTemplate jdbc;

    @Override
    public boolean supports(BillDescriptor descriptor) {
        return descriptor.masterData() == null && ("METADATA".equals(descriptor.definitionSource()) ||
                codes.contains(descriptor.objectKey()) && descriptor.operations().contains(BillDescriptor.Operation.READ) && codes.operations(descriptor.objectKey()) instanceof CodeBillProjection);
    }

    @Override
    public BillDescriptor authorize(String key, int version, Set<String> fields) {
        BillChecks.requireContext(key, version);
        BillWorkflowIdentity.requireInteractive();
        if (codes.contains(key)) {
            var descriptor = gateway.authorizedDefinition(key, version, BillDescriptor.Operation.READ);
            check(supports(descriptor), "代码单据未开放批量查询");
            return descriptor;
        }
        var access = reader.request(key, version, "listPage");
        check(!access.model().hasMasterData(), "报表只允许绑定业务单据");
        fields.forEach(access.fields()::requireRead);
        return BillDescriptors.published(access.model(), version);
    }

    @Override
    public Result load(String key, int version, Set<String> fields, Range range) {
        var descriptor = authorize(key, version, fields);
        if (range.printing()) {
            check(!range.ids().isEmpty() && range.ids().size() <= 100 && range.ids().stream().distinct().count() == range.ids().size(), "请选择 1 至 100 张不同的单据");
            check(!codes.contains(key), "当前代码单据未开放独立打印");
        } else {
            check(range.start() != null && range.end() != null && !range.end().isBefore(range.start()) && range.end().isBefore(range.start().plusYears(10)), "请指定十年内的业务日期");
            if (codes.contains(key)) {
                return new Result(descriptor, ((CodeBillProjection) codes.operations(key)).project(range));
            }
        }
        var access = reader.request(key, version, range.printing() ? "print" : "listPage");
        var ids = range.printing() ? range.ids() : visible(access, range);
        var documents = records.load(access, ids, fields, LIMIT).stream().map(BillExchangeGateway.Record::bill).toList();
        return new Result(descriptor, documents);
    }

    private List<Long> visible(BillRuntimeReader.Access access, Range range) {
        var model = access.model();
        var head = model.entities().getFirst();
        var args = new ArrayList<>();
        String owners = references.listQuery(model).visibleOwnerIds(head, access.orgId(), access.userId(), args);
        String sql = "SELECT id FROM " + BillTableFields.table(model, head) + " WHERE id IN (" + owners + ") AND biz_date BETWEEN ? AND ?";
        args.add(range.start());
        args.add(range.end());
        if (!range.statuses().isEmpty()) {
            sql += " AND bill_status=ANY(?)";
            args.add(new SqlArrayValue("varchar", range.statuses().toArray()));
        }
        var ids = jdbc.queryForList(sql + " ORDER BY biz_date DESC,id DESC LIMIT " + (LIMIT + 1), Long.class, args.toArray());
        check(ids.size() <= LIMIT, "报表单据超过 " + LIMIT + " 张，请缩小业务日期范围");
        return ids;
    }
}
