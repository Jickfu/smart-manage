package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appworkspace.mapper.WorkspaceFormulaMapper;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceFormulaEntity;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaForm.Example;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaPublishForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaTestForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceFormulaResultVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceFormulaVO;
import sm.domain.sys.development.formula.contract.FormulaCalls;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.domain.sys.development.formula.contract.FormulaDefinition;
import sm.domain.sys.development.formula.contract.FormulaFunction;
import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.domain.sys.development.formula.contract.PublishedFormula;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkspaceFormulaService implements PublishedFormula {
    private static final Pattern CUSTOM_KEY = Pattern.compile("custom\\.([a-z][a-z0-9_]{0,39})\\.v([1-9][0-9]{0,8})");
    private final FormulaCatalog functions;
    private final WorkspaceFormulaMapper mapper;
    private final WorkspaceFormulaTxService tx;
    private final JsonMapper json;

    @Override
    public FormulaDefinition published(String key) {
        var custom = CUSTOM_KEY.matcher(key);
        check(custom.matches(), "请指定已发布的公式版本");
        var definition = published(List.of(custom)).get(key);
        check(definition != null, "未找到指定的已发布公式版本");
        return definition;
    }

    public List<FormulaSignature> catalog() {
        var published = mapper.selectList(new LambdaQueryWrapper<WorkspaceFormulaEntity>()
                .select(WorkspaceFormulaEntity::getDefinition).eq(WorkspaceFormulaEntity::getReleased, true)
                .orderByAsc(WorkspaceFormulaEntity::getNumber).orderByDesc(WorkspaceFormulaEntity::getRevision));
        return Stream.concat(functions.list().stream(), published.stream().map(entity -> read(entity).signature())).toList();
    }

    public List<WorkspaceFormulaVO> versions() {
        return mapper.selectList(new LambdaQueryWrapper<WorkspaceFormulaEntity>()
                .orderByAsc(WorkspaceFormulaEntity::getNumber).orderByDesc(WorkspaceFormulaEntity::getRevision))
                .stream().map(this::view).toList();
    }

    @BizLog(value = "保存公式草稿", recordRequest = false, recordResponse = false)
    public WorkspaceFormulaVO save(WorkspaceFormulaForm form) {
        var formula = resolve(form);
        verifyExamples(form.tests());
        var command = new WorkspaceFormulaEntity();
        command.setNumber(form.number());
        command.setRevision(form.revision());
        command.setId(form.id());
        command.setVersion(form.version());
        command.setDefinition(json.writeValueAsString(formula));
        command.setTests(json.writeValueAsString(form.tests()));
        return view(tx.save(command));
    }

    @BizLog(value = "发布公式", recordRequest = false, recordResponse = false)
    public WorkspaceFormulaVO publish(WorkspaceFormulaPublishForm form) {
        check(form.id() != null && form.version() != null, "请选择已保存的公式草稿");
        var saved = mapper.selectById(form.id());
        check(saved != null && !saved.getReleased() && form.version().equals(saved.getVersion()), "公式草稿已变化，请刷新后重试");
        var draft = read(saved);
        List<Example> examples = json.readValue(saved.getTests(), new TypeReference<>() {
        });
        // 草稿保存后，被引用的公式版本可能才完成发布。始终用本次实际试算通过的依赖覆盖草稿快照。
        var formula = resolve(new WorkspaceFormulaForm(saved.getId(), saved.getVersion(), saved.getNumber(), saved.getRevision(),
                draft.name(), draft.description(), draft.parameters(), draft.returnType(), draft.expression(), examples));
        var results = run(functions.compile(formula.key(), formula), examples);
        check(results.stream().noneMatch(item -> Boolean.FALSE.equals(item.matches())), "试算结果与期望值不符，请核对用例后再发布");
        return view(tx.publish(form.id(), form.version(), json.writeValueAsString(formula)));
    }

    @BizLog(value = "试算函数", recordRequest = false, recordResponse = false)
    public List<WorkspaceFormulaResultVO> simulate(WorkspaceFormulaTestForm request) {
        check((request.draft() != null) != (request.key() != null), "请指定已有函数或公式草稿");
        if (request.draft() != null) {
            var formula = resolve(request.draft());
            return run(functions.compile(formula.key(), formula), request.draft().tests());
        }
        var custom = CUSTOM_KEY.matcher(request.key());
        var definition = custom.matches() ? published(List.of(custom)).get(request.key()) : null;
        return run(functions.compile(request.key(), definition), request.tests());
    }

    private List<WorkspaceFormulaResultVO> run(FormulaFunction function, List<Example> examples) {
        verifyExamples(examples);
        check(!examples.isEmpty(), "请至少填写一个试算用例");
        var results = new ArrayList<WorkspaceFormulaResultVO>();
        for (var example : examples) {
            check(example.arguments().stream().noneMatch(Objects::isNull), "请填写试算用例的所有参数");
            Object actual = function.apply(example.arguments());
            results.add(new WorkspaceFormulaResultVO(actual, example.expected() == null ? null : functions.matches(function.signature(), actual, example.expected())));
        }
        return results;
    }

    private static void verifyExamples(List<Example> examples) {
        check(examples != null && examples.size() <= 10, "最多保存 10 个试算用例");
        for (var example : examples) {
            check(example != null && example.arguments() != null && example.arguments().size() <= 16 && example.arguments().stream().allMatch(WorkspaceFormulaService::scalar)
                    && scalar(example.expected()), "请核对用例参数及期望值");
        }
    }

    private static boolean scalar(Object value) {
        return value == null || value instanceof Boolean || value instanceof String text && text.length() <= 1024;
    }

    /** 草稿可含尚未完成的表达式。缺失依赖在试算和正式发布时由同一编译器定位。 */
    private FormulaDefinition resolve(WorkspaceFormulaForm form) {
        check(form.number() != null && form.number().matches("[a-z][a-z0-9_]{0,39}") && form.revision() > 0 && form.revision() <= 999999999, "函数编码应由小写字母开头，最多 40 位字母、数字或下划线，版本为正整数");
        check(form.name() != null && !form.name().isBlank() && form.name().length() <= 80 && (form.description() == null || form.description().length() <= 500), "请核对函数名称和说明");
        check(form.expression() != null && form.expression().length() <= 1024 && form.parameters() != null && form.parameters().size() <= 16, "最多 16 个参数，表达式最多 1024 个字符");
        check(form.returnType() != null && form.returnType().length() <= 16 && form.parameters().stream().allMatch(item -> item != null && item.key() != null && item.key().length() <= 40 && item.name() != null && item.name().length() <= 40 && item.type() != null && item.type().length() <= 16), "请核对公式参数");
        var references = FormulaCalls.references(form.expression()).stream().map(CUSTOM_KEY::matcher).filter(Matcher::matches).toList();
        check(references.size() <= 16, "最多直接依赖 16 个在线公式");
        // 依赖顺序参与快照摘要，按表达式首次引用的顺序恢复，不依赖数据库返回顺序。
        var versions = published(references);
        var dependencies = references.stream().map(Matcher::group).map(versions::get).filter(Objects::nonNull).toList();
        var definition = new FormulaDefinition("custom." + form.number() + ".v" + form.revision(), form.name(), form.description(),
                form.parameters(), form.returnType(), form.expression(), dependencies);
        check(json.writeValueAsBytes(definition).length <= 65536, "公式及依赖快照超过 64 KiB 上限");
        return definition;
    }

    private Map<String, FormulaDefinition> published(List<Matcher> versions) {
        if (versions.isEmpty()) {
            return Map.of();
        }
        // 编码与版本成对匹配，避免两个独立 IN 条件混入未引用的版本。
        var query = new LambdaQueryWrapper<WorkspaceFormulaEntity>()
                .select(WorkspaceFormulaEntity::getDefinition)
                .eq(WorkspaceFormulaEntity::getReleased, true)
                .and(group -> versions.forEach(version -> group.or(pair -> pair
                        .eq(WorkspaceFormulaEntity::getNumber, version.group(1))
                        .eq(WorkspaceFormulaEntity::getRevision, Integer.parseInt(version.group(2))))));
        return mapper.selectList(query).stream().map(this::read).collect(Collectors.toMap(FormulaDefinition::key, Function.identity()));
    }

    private FormulaDefinition read(WorkspaceFormulaEntity entity) {
        return json.readValue(entity.getDefinition(), FormulaDefinition.class);
    }

    private WorkspaceFormulaVO view(WorkspaceFormulaEntity entity) {
        return new WorkspaceFormulaVO(entity.getId(), entity.getVersion(), entity.getNumber(), entity.getRevision(), entity.getReleased(), read(entity), json.readValue(entity.getTests(), new TypeReference<>() {
        }));
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }
}
