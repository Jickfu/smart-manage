package sm.domain.sys.development.billexchange.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Purpose;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway.Session;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billexchange.contract.CodeBillExchange;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.model.form.BillExchangeReceiptForm;
import sm.domain.sys.development.billexchange.model.vo.BillExchangeColumnsVO;
import sm.domain.sys.development.billexchange.model.vo.BillImportResultVO;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelDataRow;
import sm.system.json.CommandFingerprint;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billexchange.service.ExchangeTemplate.require;

@Service
@Transactional(rollbackFor = Exception.class)
class BillExchangeTxService {
    private final BillExchangeGateway designed;
    private final BillObjectGateway gateway;
    private final Map<String, CodeBillExchange> providers;
    private final JdbcTemplate jdbc;
    private final CurrentUserContext user;

    BillExchangeTxService(BillExchangeGateway designed, BillObjectGateway gateway, List<CodeBillExchange> providers, JdbcTemplate jdbc, CurrentUserContext user) {
        this.designed = designed;
        this.gateway = gateway;
        this.providers = providers.stream().collect(Collectors.toUnmodifiableMap(CodeBillExchange::objectKey, Function.identity()));
        this.jdbc = jdbc;
        this.user = user;
    }

    private Session open(String key, Integer version, Long orgId, Purpose purpose) {
        require(key != null && !key.isBlank() && version != null && version > 0, "请指定业务对象及发布版本");
        require(Objects.equals(user.getOrgId(), orgId), "当前组织已切换，请重新打开数据交换");
        var provider = providers.get(key);
        return provider == null ? designed.open(key, version, orgId, purpose) : new CodeExchangeSession(provider, gateway, version, purpose);
    }

    private Session open(BillExchangeForm form, Purpose purpose) {
        require(form != null && form.getLayout() != null, "请选择交换模板");
        require(purpose != Purpose.IMPORT || form.getLayout() == DataExportLayout.IMPORT_TEMPLATE, "请选择导入模板");
        return open(form.getObjectKey(), form.getPublishedVersion(), form.getExpectedOrgId(), purpose);
    }

    public BillExchangeColumnsVO columns(BillExchangeForm form) {
        var purpose = form != null && form.getLayout() == DataExportLayout.EXPORT_TEMPLATE ? Purpose.EXPORT : Purpose.COLUMNS;
        return new ExchangeTemplate(open(form, purpose), form.getLayout()).available();
    }

    public List<String> importHeaders(BillExchangeForm form) {
        return new ExchangeTemplate(open(form, Purpose.IMPORT), form.getLayout()).select(form.getColumns()).stream().map(ExchangeTemplate.Binding::title).toList();
    }

    public ExchangeExport export(BillExchangeForm form) {
        return ExchangeExport.prepare(open(form, Purpose.EXPORT), form);
    }

    private record Content(List<BillExchangeForm.Column> columns, List<ExcelDataRow> rows) {
    }

    private record Receipt(String objectKey, int version, boolean initialization, String digest, int total, int skipped) {
        BillImportResultVO result() {
            return ExchangeImport.committed(total, skipped);
        }
    }

    public BillImportResultVO execute(BillExchangeForm form, UUID requestId, List<String> headers, List<ExcelDataRow> rows, boolean preview, boolean initialization) {
        var session = open(form, Purpose.IMPORT);
        var columns = new ExchangeTemplate(session, form.getLayout()).select(form.getColumns());
        require(headers.equals(columns.stream().map(ExchangeTemplate.Binding::title).toList()), "导入列已变更，请重新下载模板");
        var batch = new ExchangeImport(session, form.getExpectedOrgId(), columns, initialization);
        if (preview) {
            return batch.execute(rows, true);
        }
        require(rows.size() <= ExchangeTemplate.IMPORT_LIMIT, "导入数据超过单次上限");
        var digest = CommandFingerprint.of(new Content(columns.stream().map(column -> new BillExchangeForm.Column(column.key(), column.title())).toList(), rows));
        // 只保存成功回执。网络中断时原请求可在锁释放后重放，原事务回滚则重新处理整批。
        jdbc.queryForObject("SELECT 1 FROM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 731922))", Integer.class, requestId.toString());
        var previous = receipt(form.getObjectKey(), form.getPublishedVersion(), requestId);
        if (previous != null) {
            require(initialization == previous.initialization() && digest.equals(previous.digest()), "同一批次不能更换模板、数据或导入方式");
            return previous.result();
        }
        var result = batch.execute(rows, false);
        int skipped = batch.skipped();
        jdbc.update("""
                INSERT INTO t_sys_bill_import_receipt (org_id,create_user,request_id,object_key,published_version,initialization,digest,total,skipped)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, user.getOrgId(), user.getUserId(), requestId, form.getObjectKey(), form.getPublishedVersion(), initialization, digest, result.total(), skipped);
        return result;
    }

    public BillImportResultVO result(BillExchangeReceiptForm form) {
        require(form != null && form.requestId() != null, "请指定批次请求标识");
        open(form.objectKey(), form.publishedVersion(), form.expectedOrgId(), Purpose.RECEIPT);
        var receipt = receipt(form.objectKey(), form.publishedVersion(), form.requestId());
        return receipt == null ? new BillImportResultVO(true, List.of(), 0, 0, 0, List.of(), List.of()) : receipt.result();
    }

    private Receipt receipt(String objectKey, int version, UUID requestId) {
        var previous = jdbc.query("""
                SELECT object_key,published_version,initialization,digest,total,skipped FROM t_sys_bill_import_receipt
                WHERE org_id=? AND create_user=? AND request_id=?
                """, (row, index) -> new Receipt(row.getString(1), row.getInt(2), row.getBoolean(3), row.getString(4), row.getInt(5), row.getInt(6)),
                user.getOrgId(), user.getUserId(), requestId);
        if (previous.isEmpty()) {
            return null;
        }
        var receipt = previous.getFirst();
        require(objectKey.equals(receipt.objectKey()) && version == receipt.version(), "同一批次不能更换业务对象或发布版本");
        return receipt;
    }
}
