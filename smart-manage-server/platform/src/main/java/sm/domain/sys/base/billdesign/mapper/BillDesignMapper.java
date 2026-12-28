package sm.domain.sys.base.billdesign.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.billdesign.model.entity.BillDesignEntity;

@Mapper
public interface BillDesignMapper extends BaseMapper<BillDesignEntity> {
    @Select("SELECT id, object_key,name,version,published_version FROM t_sys_bill_design ORDER BY update_time DESC,id")
    List<BillDesignEntity> summaries();

    @Select("SELECT definition FROM t_sys_bill_release WHERE design_id=#{id} AND published_version=#{version}")
    String release(long id, int version);

    record Published(int publishedVersion, String definition) {
    }

    @Select("""
        SELECT b.published_version,b.definition
        FROM t_sys_bill_design a JOIN t_sys_bill_release b
        ON b.design_id=a.id AND b.published_version=a.published_version
        WHERE a.object_key=#{objectKey}
        """)
    Published published(String objectKey);

    @Select("SELECT * FROM t_sys_bill_design WHERE object_key=#{objectKey}")
    BillDesignEntity find(String objectKey);

    @Select("SELECT * FROM t_sys_bill_design WHERE object_key=#{objectKey} FOR UPDATE")
    BillDesignEntity lockDesign(String objectKey);
}
