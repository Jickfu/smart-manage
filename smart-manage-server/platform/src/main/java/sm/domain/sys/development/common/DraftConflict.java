package sm.domain.sys.development.common;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 成员提供方按自己的草稿契约阻止覆盖。调用方只取得正式版号，不读取现场草稿正文。 */
public final class DraftConflict extends BizException {
    private final int publishedVersion;

    private DraftConflict(int publishedVersion, String reason) {
        super(ResultEnum.PARAM_ERROR, reason);
        this.publishedVersion = publishedVersion;
    }

    public int publishedVersion() {
        return publishedVersion;
    }

    public static void require(boolean unchanged, int publishedVersion, String reason) {
        if (!unchanged) {
            throw new DraftConflict(publishedVersion, reason);
        }
    }
}
