package sm.domain.sys.development.report.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;

/** 方案负责归属、基线与整包事务。报表模块负责发布约束、候选源单版本重绑及登记页面。 */
public interface ReportDelivery {
    /** 只交付发布版。changed 表示本地另有未发布修改。 */
    record Published<T>(int version, T definition, boolean changed) {
    }

    /** 首次安装 previousVersion 为零且 previous 为空。定义未变时保留原发布版本。 */
    record Plan<T>(int previousVersion, T previous, int version, T definition) {
    }

    List<Published<ReportDefinition>> published();

    List<ReportDefinition> dependingOn(Set<String> rules);

    /** 读取报表列名供示例排版，不执行报表，不读取业务数据。 */
    List<String> printLabels(String key, int version);

    Plan<ReportDefinition> planDraft(String key, BillDescriptor source);

    Plan<HomeLayout> planHomeDraft(String application, Map<String, ReportDefinition> reports);

    void publishDraft(Plan<ReportDefinition> plan);

    void publishHomeDraft(String application, Plan<HomeLayout> plan);

    /** 无发布版时返回 null。 */
    Published<ReportDefinition> find(String reportKey);

    /** 首页随目录交付，无发布版时返回 null。 */
    Published<HomeLayout> home(String application);

    /** 仅解析经方案计量规则声明的包外代码对象，未装配或版本不匹配立即拒绝安装。 */
    BillDescriptor codeSource(ReportDefinition report);

    /** 按候选单据核验字段并重绑版本。尚待创建的应用没有本地 ID，仍须核对全局功能和权限占用。 */
    Plan<ReportDefinition> plan(ReportDefinition report, BillDescriptor source, String creatingApplication);

    /** 只能引用同一方案已预检的报表。两种预检均不得覆盖现场未发布的草稿。 */
    Plan<HomeLayout> planHome(String application, HomeLayout layout, Map<String, ReportDefinition> reports);

    /** 返回依赖将要换版的源单的已发布报表键。 */
    List<String> affected(Set<String> objectKeys);

    /** 上层事务在单据前依次锁首页、报表。仅升级报表也应锁住现场首页，避免与合计卡片发布交叉。 */
    void lock(Set<String> reportKeys, String homeApplication);

    void install(Plan<ReportDefinition> plan);

    void installHome(String application, Plan<HomeLayout> plan);
}
