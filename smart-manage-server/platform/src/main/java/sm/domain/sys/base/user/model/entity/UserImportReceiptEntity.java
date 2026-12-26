package sm.domain.sys.base.user.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/**
 * 按导入请求累计每个已提交批次的结果，禁止写入密码、表单及文件内容。
 */
@Data
@TableName("t_sys_user_import_receipt")
public class UserImportReceiptEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 客户端生成的导入请求标识
     */
    private String requestId;
    /**
     * 导入发起用户ID
     */
    private Long ownerUserId;
    /**
     * 源文件内容与导入参数的联合摘要
     */
    private String requestDigest;
    /**
     * 受控导入结果，包含已提交行号与原始文件制品引用
     */
    private String resultJson;
    /**
     * 明细是否已过期并收敛为统计结果
     */
    private Boolean summarized;
    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    /**
     * 最后一次批次提交或结果登记时间
     */
    private LocalDateTime updateTime;
    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
