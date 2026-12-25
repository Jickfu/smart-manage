package sm.domain.sys.base.attachment.contract;

import java.io.IOException;
import java.util.List;

/** 供其他业务领域绑定、读取和清理聚合附件的稳定契约。 */
public interface AttachmentGateway {

    void promoteForAggregate(AttachmentPromoteCommand command) throws IOException;

    void deleteForAggregate(String bizType, String bizId) throws IOException;

    /** 仅限调用方持有主单写锁且已校验提交权限时，参与事务读取本单材料。 */
    List<AttachmentReference> listForAggregate(String bizType, String bizId);

    List<AttachmentReference> listByBiz(String bizType, String bizId);
}
