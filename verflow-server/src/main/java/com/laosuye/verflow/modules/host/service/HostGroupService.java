package com.laosuye.verflow.modules.host.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.host.dto.HostGroupCount;
import com.laosuye.verflow.modules.host.dto.HostGroupRequest;
import com.laosuye.verflow.modules.host.dto.HostGroupResponse;
import com.laosuye.verflow.modules.host.entity.HostGroup;
import com.laosuye.verflow.modules.host.mapper.HostGroupMapper;
import com.laosuye.verflow.modules.host.mapper.HostMapper;
import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 主机分组管理服务，负责默认分组保护和含主机分组的删除校验。
 *
 * @author laosuye
 */
@Service
public class HostGroupService {

    private static final Logger LOGGER = LoggerFactory.getLogger(HostGroupService.class);

    /** 主机分组数据访问对象。 */
    @Resource
    private HostGroupMapper hostGroupMapper;

    /** 主机数据访问对象，用于校验分组是否仍包含主机。 */
    @Resource
    private HostMapper hostMapper;

    /** 查询左侧主机分组列表及每个分组的主机数量。 */
    public List<HostGroupResponse> list() {
        List<HostGroup> groups = hostGroupMapper.selectList(Wrappers.<HostGroup>lambdaQuery()
                .orderByDesc(HostGroup::getIsDefault)
                .orderByAsc(HostGroup::getGroupName));
        if (groups.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> groupIds = groups.stream().map(HostGroup::getId).toList();
        Map<Long, Long> hostCountMap = hostGroupMapper.countHostsByGroupIds(groupIds).stream()
                .collect(Collectors.toMap(HostGroupCount::hostGroupId, HostGroupCount::hostCount));
        return groups.stream()
                .map(group -> new HostGroupResponse(
                        group.getId(),
                        group.getGroupName(),
                        group.getDescription(),
                        Integer.valueOf(1).equals(group.getIsDefault()),
                        hostCountMap.getOrDefault(group.getId(), 0L)))
                .toList();
    }

    /** 新增主机分组。 */
    @Transactional(rollbackFor = Exception.class)
    public HostGroupResponse create(HostGroupRequest request) {
        String groupName = request.groupName().trim();
        ensureGroupNameAvailable(groupName, null);
        HostGroup group = new HostGroup();
        group.setGroupName(groupName);
        group.setDescription(normalizeOptionalText(request.description()));
        group.setIsDefault(0);
        hostGroupMapper.insert(group);
        LOGGER.info("新增主机分组 hostGroupId={} groupName={}", group.getId(), group.getGroupName());
        return toResponse(group, 0L);
    }

    /** 修改主机分组名称和说明。 */
    @Transactional(rollbackFor = Exception.class)
    public HostGroupResponse update(Long id, HostGroupRequest request) {
        HostGroup group = getRequiredGroup(id);
        String groupName = request.groupName().trim();
        ensureGroupNameAvailable(groupName, id);
        group.setGroupName(groupName);
        group.setDescription(normalizeOptionalText(request.description()));
        hostGroupMapper.updateById(group);
        LOGGER.info("修改主机分组 hostGroupId={} groupName={}", group.getId(), group.getGroupName());
        long hostCount = hostMapper.selectCount(Wrappers.<com.laosuye.verflow.modules.host.entity.Host>lambdaQuery()
                .eq(com.laosuye.verflow.modules.host.entity.Host::getHostGroupId, id));
        return toResponse(group, hostCount);
    }

    /** 删除非默认且不包含主机的分组。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        HostGroup group = getRequiredGroup(id);
        if (Integer.valueOf(1).equals(group.getIsDefault())) {
            throw new IllegalArgumentException("默认分组不能删除");
        }
        long hostCount = hostMapper.selectCount(Wrappers.<com.laosuye.verflow.modules.host.entity.Host>lambdaQuery()
                .eq(com.laosuye.verflow.modules.host.entity.Host::getHostGroupId, id));
        if (hostCount > 0) {
            throw new IllegalArgumentException("分组下仍存在主机，无法删除");
        }
        hostGroupMapper.deleteById(id);
        LOGGER.info("删除主机分组 hostGroupId={} groupName={}", group.getId(), group.getGroupName());
    }

    /** 校验并返回未删除主机分组。 */
    public HostGroup getRequiredGroup(Long id) {
        HostGroup group = hostGroupMapper.selectById(id);
        if (group == null) {
            throw new IllegalArgumentException("主机分组不存在或已删除");
        }
        return group;
    }

    /** 确保逻辑未删除范围内的名称不重复。 */
    private void ensureGroupNameAvailable(String groupName, Long excludedId) {
        Long count = hostGroupMapper.selectCount(Wrappers.<HostGroup>lambdaQuery()
                .eq(HostGroup::getGroupName, groupName)
                .ne(excludedId != null, HostGroup::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("主机分组名称已存在");
        }
    }

    /** 构造左侧分组响应对象。 */
    private HostGroupResponse toResponse(HostGroup group, long hostCount) {
        return new HostGroupResponse(
                group.getId(),
                group.getGroupName(),
                group.getDescription(),
                Integer.valueOf(1).equals(group.getIsDefault()),
                hostCount);
    }

    /** 规范可为空的文本字段。 */
    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
