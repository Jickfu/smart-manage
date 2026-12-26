package sm.domain.sys.base.fileconfig.model.form;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 文件配置保存表单
 *
 * @author Chekfu
 */
@Data
@Schema(description = "文件配置保存表单")
public class FileConfigSaveForm {

    @Schema(description = "ID")
    private Long id;

    @Schema(description = "乐观锁版本号，修改时必传")
    private Integer version;

    @NotBlank(message = "存储类型不能为空")
    @Schema(description = "文件存储类型：LOCAL 本地、FTP、S3 兼容对象存储")
    private String storageType;

    @Schema(description = "本地目录路径")
    @Size(max = 500)
    private String localDir;

    @Schema(description = "FTP 主机")
    @Size(max = 200)
    private String ftpHost;

    @Schema(description = "FTP 端口")
    @Min(value = 1, message = "FTP 端口必须为 1 至 65535")
    @Max(value = 65535, message = "FTP 端口必须为 1 至 65535")
    private Integer ftpPort;

    @Schema(description = "FTP 用户名")
    @Size(max = 200)
    private String ftpUsername;

    @Schema(description = "FTP 密码")
    private String ftpPassword;

    @Schema(description = "FTP 远程目录")
    @Size(max = 500)
    private String ftpDir;

    @Schema(description = "FTP 被动模式")
    private Boolean ftpPassiveMode;

    @Schema(description = "S3兼容服务地址")
    @Size(max = 500)
    private String s3Endpoint;
    @Schema(description = "S3区域")
    @Size(max = 100)
    private String s3Region;
    @Schema(description = "S3私有Bucket")
    @Size(max = 255)
    private String s3Bucket;
    @Schema(description = "S3 访问标识（Access Key）")
    @Size(max = 255)
    private String s3AccessKey;
    @Schema(description = "S3 访问密钥，按现有敏感配置提交规则处理")
    private String s3SecretKey;
    @Schema(description = "是否使用Path Style")
    private Boolean s3PathStyle;
}
