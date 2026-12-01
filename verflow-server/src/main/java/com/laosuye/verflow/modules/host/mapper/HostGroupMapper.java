package com.laosuye.verflow.modules.host.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.laosuye.verflow.modules.host.entity.HostGroup;
import com.laosuye.verflow.modules.host.dto.HostGroupCount;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * 主机分组数据访问接口。
 *
 * @author laosuye
 */
public interface HostGroupMapper extends BaseMapper<HostGroup> {

    /**
     * 按分组统计未删除主机数量，供左侧分组列表展示。
     *
     * @param groupIds 主机分组主键集合
     * @return 分组与主机数量集合
     */
    List<HostGroupCount> countHostsByGroupIds(@Param("groupIds") List<Long> groupIds);
}
