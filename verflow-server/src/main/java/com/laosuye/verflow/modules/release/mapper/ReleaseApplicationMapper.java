package com.laosuye.verflow.modules.release.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.laosuye.verflow.modules.release.dto.ReleaseArtifactOptionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigOptionResponse;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * 发布申请数据访问接口,单表读写使用 BaseMapper,跨表选项查询在 XML 中维护。
 *
 * @author laosuye
 */
public interface ReleaseApplicationMapper extends BaseMapper<ReleaseApplication> {

    /**
     * 查询指定日期前缀下已使用的最大版本序号,用于生成当天递增版本号。
     * 已删除记录的版本号同样计入,避免序号回退导致版本号被重复分配。
     *
     * @param prefix 版本号日期前缀,格式为 yyyyMMdd
     * @return 当天已使用最大序号,当天暂无记录时返回 null
     */
    Integer selectMaxVersionSequence(@Param("prefix") String prefix);

    /**
     * 查询可发起发布的发布配置级联选项,仅包含启用配置、启用环境且存在启用主机的记录。
     *
     * @return 发布配置级联选项集合
     */
    List<ReleaseConfigOptionResponse> selectEnabledConfigOptions();

    /**
     * 查询可复用的打包产物选项,仅包含构建成功且制品可用的记录。
     *
     * @param applicationId 应用主键
     * @param environmentId 环境主键
     * @param applicationType 应用类型,用于限定制品类型
     * @return 打包产物选项集合,按构建完成时间倒序
     */
    List<ReleaseArtifactOptionResponse> selectArtifactOptions(@Param("applicationId") Long applicationId,
            @Param("environmentId") Long environmentId, @Param("applicationType") String applicationType);
}