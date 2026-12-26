package sm.domain.sys.base.motto.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/**
 * 头像面板按时段展示的全局箴言。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_motto")
public class MottoEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 展示时段，上午 MORNING、中午 NOON、下午 AFTERNOON、晚上 EVENING
     */
    private String period;
    /**
     * 箴言正文
     */
    private String content;
    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
