package sm.domain.sys.development.formula.contract;

/** 只能按版本键取得正式公式，草稿不参与存量数据处理。 */
public interface PublishedFormula {
    FormulaDefinition published(String key);
}
