package sm.domain.sys.development.report.contract;

import java.util.List;

/** 首页仅引用报表当前发布版。布局不保存结果、角色或个人设置。 */
public record HomeLayout(List<Card> cards) {
    public record Card(String reportKey, String title, String kind, int span) {
    }
}
