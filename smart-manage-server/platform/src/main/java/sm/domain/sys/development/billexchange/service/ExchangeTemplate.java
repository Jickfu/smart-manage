package sm.domain.sys.development.billexchange.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.model.vo.BillExchangeColumnsVO;
import sm.domain.sys.development.billexchange.model.vo.BillExchangeColumnsVO.Column;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 表头只负责展示。字段绑定、可选范围、默认值和类型均取自当次锁定的业务定义。 */
final class ExchangeTemplate {
    static final int IMPORT_LIMIT = 500;
    static final String GROUP = "group";
    static final String DATE = "bizDate";
    static final String NUMBER = "number";
    static final String PARENT = "parentNumber";
    static final String ENABLED = "enabled";
    static final String STATUS = "billStatus";
    static final String ROW_KEY = "#row";
    static final String OWNER_KEY = "#owner";

    record Binding(String key, String title, String entity, Field field) {
    }

    private final Map<String, Column> columns = new LinkedHashMap<>();
    private final Map<String, Binding> bindings = new LinkedHashMap<>();
    private final Set<String> titles = new HashSet<>();
    private final BillExchangeGateway.Session session;
    private final boolean forImport;

    ExchangeTemplate(BillExchangeGateway.Session session, DataExportLayout layout) {
        require(layout != null, "请选择交换模板");
        this.session = session;
        this.forImport = layout == DataExportLayout.IMPORT_TEMPLATE;
        var definition = session.definition();
        var master = definition.masterData();
        if (master == null) {
            if (!forImport) {
                system(NUMBER, "单据编号", false, "系统生成的业务单号");
                system(STATUS, "单据状态", false, "当前状态编码");
            } else if (!definition.entries().isEmpty()) {
                system(GROUP, "分组标识", true, "每行必填，同一张单据使用相同标识，单头只需首行填写");
            }
            system(DATE, "业务日期", forImport, "日期，格式为 yyyy-MM-dd");
        } else {
            if (!forImport || !session.automaticNumber()) {
                system(NUMBER, "编码", forImport, "资料编码，按文本填写");
            }
            if (master.tree()) {
                system(PARENT, "上级编码", false, "根节点留空，填写当前组织的有效上级编码");
            }
            if (!forImport) {
                system(ENABLED, "启用", false, "是否启用");
            }
        }
        fields("head", "", definition.fields());
        for (var entry : definition.entries()) {
            if (definition.entries().stream().anyMatch(item -> entry.id().equals(item.parentEntryId()))) {
                column(entry.key() + ROW_KEY, entry.name() + ".行标识", true, "同一单据的该分录内唯一，仅在文件中使用", entry.key(), null);
            }
            if (entry.parentEntryId() != null) {
                column(entry.key() + OWNER_KEY, entry.name() + ".父行标识", true, "填写对应父分录的行标识，不按位置配对", entry.key(), null);
            }
            fields(entry.key(), entry.name() + ".", entry.fields());
        }
    }

    private void system(String key, String title, boolean required, String description) {
        column(key, title, required, description, null, null);
    }

    private void fields(String entity, String prefix, List<Field> fields) {
        for (var field : fields) {
            if (!session.fields().readable(field.id()) || forImport && (!field.writable() || !session.fields().writable(field.id()))) {
                continue;
            }
            String key = entity + "." + field.key();
            boolean required = forImport && field.required() && !field.defaulted();
            column(key, prefix + field.name(), required, describe(field), entity, field);
        }
    }

    private void column(String key, String label, boolean required, String description, String entity, Field field) {
        var title = label.strip();
        if (!validTitle(title) || !titles.add(title)) {
            title = key;
            int sequence = 1;
            while (!titles.add(title)) {
                title = key + "_" + sequence++;
            }
        }
        columns.put(key, new Column(key, title, required, description));
        bindings.put(key, new Binding(key, title, entity, field));
    }

    private static String describe(Field field) {
        String data;
        if (field.target() != null) {
            data = "引用编码，按当前组织及可选范围匹配";
        } else if (!field.options().isEmpty()) {
            data = "枚举编码 " + field.options().stream().filter(option -> !option.disabled()).map(option -> option.value() + "（" + option.label() + "）").collect(Collectors.joining("、"));
        } else {
            data = switch (field.type()) {
                case "TEXT" -> field.maxLength() == null ? "文本" : "文本，最多 " + field.maxLength() + " 字";
                case "DATE" -> "日期，格式为 yyyy-MM-dd";
                case "DATETIME" -> "日期时间，格式为 yyyy-MM-dd HH:mm:ss";
                case "INTEGER" -> "整数";
                case "DECIMAL" -> field.scale() == null ? "数值" : "数值，最多 " + field.scale() + " 位小数";
                case "BOOLEAN" -> "是或否";
                default -> throw new BizException(ResultEnum.PARAM_ERROR, "暂不支持该字段类型：" + field.name());
            };
        }
        return field.type().startsWith("MULTI_") ? data + "，多个编码以 | 分隔" : data;
    }

    BillExchangeColumnsVO available() {
        return new BillExchangeColumnsVO(List.copyOf(columns.values()), IMPORT_LIMIT, ExcelWorkbookService.MAX_COLUMNS);
    }

    List<Binding> select(List<BillExchangeForm.Column> requested) {
        require(requested == null || !requested.isEmpty(), "请选择交换字段");
        var chosen = new ArrayList<Binding>();
        if (requested == null) {
            chosen.addAll(bindings.values());
        } else {
            var keys = new HashSet<String>();
            var headers = new HashSet<String>();
            for (var column : requested) {
                require(column != null && bindings.containsKey(column.key()) && keys.add(column.key()), "交换字段重复或不可用，请重新选择");
                var source = bindings.get(column.key());
                String title = column.title() == null ? "" : column.title().strip();
                require(validTitle(title) && headers.add(title), "列标题应为 1 至 80 个字符，不能重复或含控制字符");
                chosen.add(new Binding(source.key(), title, source.entity(), source.field()));
            }
            for (var column : columns.values()) {
                require(!column.required() || keys.contains(column.key()), "请保留必需列：" + column.title());
            }
        }
        require(!chosen.isEmpty() && chosen.size() <= ExcelWorkbookService.MAX_COLUMNS, "请选择 1 至 64 列，必要时缩小字段范围");
        return List.copyOf(chosen);
    }

    private static boolean validTitle(String title) {
        return !title.isEmpty() && title.length() <= 80 && title.chars().noneMatch(Character::isISOControl);
    }

    static void require(boolean valid, String detail) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, detail);
        }
    }
}
