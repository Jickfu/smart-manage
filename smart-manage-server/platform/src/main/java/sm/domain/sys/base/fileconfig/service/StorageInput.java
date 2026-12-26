package sm.domain.sys.base.fileconfig.service;

import java.net.URI;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 保存和测试均在本地校验位置格式，不在保存事务中访问远程服务。 */
final class StorageInput {
    private StorageInput() {
    }

    static Path localDirectory(String directory) {
        if (directory == null || directory.isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "本地存储目录不能为空");
        }
        try {
            return Path.of(directory);
        } catch (InvalidPathException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "本地存储目录格式错误");
        }
    }

    static void ftpDirectory(String directory) {
        if (directory != null) {
            for (String segment : directory.replace('\\', '/').split("/")) {
                if (".".equals(segment) || "..".equals(segment)) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "FTP 目录不允许包含相对路径片段");
                }
            }
        }
    }

    static void s3Endpoint(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null && uri.getQuery() == null
                    && uri.getFragment() == null && uri.getPort() != 0 && uri.getPort() <= 65535) {
                return;
            }
        } catch (IllegalArgumentException exception) {
            // 统一返回字段提示，原始 URI 中可能误填了凭据。
        }
        throw new BizException(ResultEnum.PARAM_ERROR, "S3 Endpoint 必须为有效的 HTTP(S) 地址，不能包含凭据、查询参数或片段");
    }
}
