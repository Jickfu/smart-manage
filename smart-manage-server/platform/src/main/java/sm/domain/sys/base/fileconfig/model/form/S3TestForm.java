package sm.domain.sys.base.fileconfig.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "S3 存储桶连接检查表单")
public class S3TestForm {
    @NotBlank(message = "S3 Endpoint 不能为空")
    @Size(max = 500)
    @Schema(description = "S3 兼容服务地址")
    private String s3Endpoint;

    @NotBlank(message = "S3 Region 不能为空")
    @Size(max = 100)
    @Schema(description = "S3 区域")
    private String s3Region;

    @NotBlank(message = "Bucket 不能为空")
    @Size(max = 255)
    @Schema(description = "S3 私有存储桶")
    private String s3Bucket;

    @NotBlank(message = "Access Key 不能为空")
    @Size(max = 255)
    @Schema(description = "S3 访问标识")
    private String s3AccessKey;

    @NotBlank(message = "测试时必须重新输入 S3 Secret Key")
    @Schema(description = "仅用于本次测试的 S3 访问密钥")
    private String s3SecretKey;

    @Schema(description = "是否使用 Path Style")
    private Boolean s3PathStyle;
}
