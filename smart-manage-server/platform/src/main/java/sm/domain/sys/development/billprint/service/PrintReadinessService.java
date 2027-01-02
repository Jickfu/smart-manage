package sm.domain.sys.development.billprint.service;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.exception.BizException;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.storage.FileStorageServiceFactory;

/** 只检查已发布模板、文件服务配置和当前实例的字体路径。不创建文件、不外连存储。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class PrintReadinessService {
    private final JsonMapper json;
    private final BillReadinessService bills;
    private final ReportDelivery reports;
    private final JdbcTemplate jdbc;
    private final PdfLayout pdf;
    private final FileStorageServiceFactory storage;

    public record Template(String key, String name, int version, String source, boolean report, boolean enabled, int sourceVersion) {
    }

    public record Column(String position, String field) {
    }

    public List<Template> templates(String application, boolean includeReports) {
        // 不读取现场草稿、图片正文或业务记录。发布指针失效也保留对应的诊断入口。
        return jdbc.query("""
                SELECT draft.template_key,release.definition::jsonb->>'name',draft.published_version,draft.source_key,
                       draft.purpose,release.definition::jsonb->>'enabled',release.definition::jsonb->>'sourceVersion'
                  FROM t_sys_print_template draft LEFT JOIN t_sys_print_version release
                    ON release.template_key=draft.template_key AND release.published_version=draft.published_version
                 WHERE draft.published_version>0 AND starts_with(draft.template_key,?) AND (draft.purpose='BILL' OR ?)
                 ORDER BY draft.template_key
                """, (row, index) -> new Template(row.getString(1), row.getString(2) == null ? "缺少发布版本" : row.getString(2), row.getInt(3),
                row.getString(4), "REPORT".equals(row.getString(5)), row.getBoolean(6), row.getInt(7)), application + ".", includeReports);
    }

    public record Validation(Template template, List<Column> columns, String error) {
    }

    private record Release(String key, int version, PrintTemplate definition) {
    }

    /** 同一输出任务共用一个来源。批量读取选中的正式版，不解析任何现场草稿。 */
    public List<Validation> verify(List<Template> selected) {
        if (selected.isEmpty()) {
            return List.of();
        }
        var first = selected.getFirst();
        var keys = selected.stream().map(Template::key).toArray(String[]::new);
        var releases = jdbc.query("""
                SELECT release.template_key,release.published_version,release.definition
                  FROM t_sys_print_template draft JOIN t_sys_print_version release
                    ON release.template_key=draft.template_key AND release.published_version=draft.published_version
                 WHERE draft.template_key=ANY(?) AND draft.source_key=?
                """, (row, index) -> new Release(row.getString(1), row.getInt(2), json.readValue(row.getString(3), PrintTemplate.class)),
                keys, first.source()).stream().collect(Collectors.toMap(Release::key, item -> item));
        var bill = first.report() ? null : bills.dependency(first.source(), first.source());
        var report = first.report() ? reports.find(first.source()) : null;
        return selected.stream().map(item -> {
            try {
                var published = releases.get(item.key());
                PrintStore.check(published != null && published.version() == item.version(), "模板缺少对应的发布版本");
                var columns = verify(item, published.definition(), bill, report == null ? null : report.version());
                return new Validation(item, columns, null);
            } catch (BizException failure) {
                return new Validation(item, List.of(), failure.getMsg());
            }
        }).toList();
    }

    private static List<Column> verify(Template selected, PrintTemplate template, BillDescriptor bill, Integer reportVersion) {
        PrintStore.check(template.enabled(), "模板已停用，请先启用并发布或选择其他模板");
        PrintStore.check(template.sourceKey().equals(selected.source()) && template.key().equals(selected.key()) && selected.report() == template.report(),
                "模板登记与正式版不一致");
        PrintStore.check(template.report() ? reportVersion != null : bill != null, "模板来源尚未发布");
        int sourceVersion = template.report() ? reportVersion : bill.version();
        PrintStore.check(template.sourceVersion() == sourceVersion, "来源已换版，模板绑定第 " + template.sourceVersion() + " 版，当前为第 " + sourceVersion + " 版");
        PrintStore.validate(template, bill, template.report() ? sourceVersion : null);
        var columns = new ArrayList<Column>();
        template.head().forEach(field -> columns.add(new Column("单头", field)));
        template.columns().forEach(field -> columns.add(new Column("分录 / " + template.entryId(), field)));
        template.children().forEach(field -> columns.add(new Column("子分录 / " + template.childId(), field)));
        if (template.barcodeField() != null) {
            columns.add(new Column("条码", template.barcodeField()));
        }
        if (template.qrField() != null) {
            columns.add(new Column("二维码", template.qrField()));
        }
        return List.copyOf(columns);
    }

    public boolean fontAvailable() {
        try {
            return Files.isReadable(pdf.font());
        } catch (BizException | InvalidPathException | SecurityException failure) {
            return false;
        }
    }

    public boolean storageConfigured() {
        try {
            // 复用文件中心的有效配置解析，只核对路由，不回传存储位置及异常原文。
            return storage.getService() != null;
        } catch (BizException failure) {
            return false;
        }
    }
}
