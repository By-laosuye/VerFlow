package com.laosuye.verflow.modules.host.dto;

/**
 * 左侧主机分组展示数据。
 *
 * @param id 主键
 * @param groupName 分组名称
 * @param description 分组说明
 * @param defaultGroup 是否默认分组
 * @param hostCount 分组内主机数量
 * @author laosuye
 */
public record HostGroupResponse(
        Long id,
        String groupName,
        String description,
        boolean defaultGroup,
        long hostCount) {
}
