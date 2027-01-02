package sm.domain.sys.development.billprint.contract;

import java.util.List;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;

/** 方案只交付已发布版式，安装按实际落地单据或报表版本重新检查并绑定。 */
public interface PrintDelivery {
    record Published(int version, PrintTemplate definition, boolean changed) {
    }

    record Plan(int previousVersion, PrintTemplate previous, int version, PrintTemplate definition) {
    }

    List<Published> published();

    /** 为即将换版的单据或报表列出仍在使用的正式版式。 */
    List<String> affected(java.util.Set<String> sources);

    Published findPublished(String key, boolean lock);

    Plan plan(PrintTemplate template, BillDescriptor bill, Integer reportVersion);

    Plan planDraft(String key, BillDescriptor bill, Integer reportVersion);

    void publishDraft(Plan plan);

    void install(Plan plan);
}
