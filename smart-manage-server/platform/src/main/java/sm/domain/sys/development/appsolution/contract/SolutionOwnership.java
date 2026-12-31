package sm.domain.sys.development.appsolution.contract;

/** 安装目标的受管成员只能由所属方案升级，来源环境仍可独立迭代。 */
public interface SolutionOwnership {
    void requireLocalPublication(String kind, String key);
}
