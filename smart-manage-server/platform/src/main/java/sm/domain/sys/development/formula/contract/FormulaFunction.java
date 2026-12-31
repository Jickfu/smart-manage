package sm.domain.sys.development.formula.contract;

import java.util.List;

/**
 * 由部署方声明的无状态纯函数。禁止访问数据库、外部服务、登录态或时钟，允许设计期试算。
 * 布尔实参为 Boolean，数值与日期按无损文本传递。实现或签名变更需登记新版本键。
 */
public interface FormulaFunction {
    FormulaSignature signature();

    Object apply(List<Object> arguments);
}
