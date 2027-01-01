package sm.domain.sys.development.billdesign.contract;

import java.util.List;

/** 单据独立换版时由下游参与方核对已发布依赖，只提供当前操作人可见的处理建议。 */
public interface BillPublicationImpact {
    List<String> issues(String objectKey);
}
