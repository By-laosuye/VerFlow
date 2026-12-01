package com.laosuye.verflow.modules.host.dto;

/**
 * 主机分组主键与主机数量的聚合结果。
 *
 * @param hostGroupId 主机分组主键
 * @param hostCount 未删除主机数量
 * @author laosuye
 */
public record HostGroupCount(Long hostGroupId, Long hostCount) {
}
