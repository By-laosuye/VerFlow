package com.laosuye.verflow.modules.system.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import com.laosuye.verflow.modules.system.dto.ChangePasswordRequest;
import com.laosuye.verflow.modules.system.dto.SysUserCreateRequest;
import com.laosuye.verflow.modules.system.dto.SysUserPasswordRequest;
import com.laosuye.verflow.modules.system.dto.SysUserResponse;
import com.laosuye.verflow.modules.system.dto.SysUserUpdateRequest;
import com.laosuye.verflow.modules.system.entity.SysUser;
import com.laosuye.verflow.modules.system.mapper.SysUserMapper;
import jakarta.annotation.Resource;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 系统用户管理服务。所有登录用户功能对等，本服务只负责账号生命周期与显示名解析，不做角色权限。
 *
 * @author laosuye
 */
@Service
public class SysUserService {

    private static final Logger LOGGER = LoggerFactory.getLogger(SysUserService.class);

    /** 系统用户主键，用于无登录上下文的历史记录。 */
    private static final long SYSTEM_USER_ID = 0L;

    /** 查不到用户时展示的兜底名称。 */
    private static final String SYSTEM_USER_NAME = "系统";

    /** 新增用户的默认角色：普通用户，不作为管理员接收全量消息；仅 ADMIN 参与消息兜底接收。 */
    private static final String DEFAULT_ROLE_CODE = "USER";

    @Resource
    private SysUserMapper sysUserMapper;

    @Autowired
    private CurrentUserProvider currentUserProvider;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** 分页查询用户列表，始终排除逻辑删除的记录。 */
    public PageResponse<SysUserResponse> page(long pageNo, long pageSize) {
        Page<SysUser> page = new Page<>(pageNo, pageSize);
        IPage<SysUser> result = sysUserMapper.selectPage(page,
                Wrappers.<SysUser>lambdaQuery().orderByDesc(SysUser::getId));
        List<SysUserResponse> records = result.getRecords().stream().map(this::toResponse).toList();
        return new PageResponse<>(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 批量解析用户主键为用户名称，供发布、构建、脚本执行记录展示操作人。 */
    public Map<Long, String> resolveNames(List<Long> userIds) {
        List<Long> distinctIds = userIds.stream()
                .filter(id -> id != null && id != SYSTEM_USER_ID)
                .distinct()
                .toList();
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        return sysUserMapper.selectList(Wrappers.<SysUser>lambdaQuery().in(SysUser::getId, distinctIds))
                .stream()
                .collect(Collectors.toMap(SysUser::getId,
                        user -> user.getDisplayName() == null || user.getDisplayName().isBlank()
                                ? user.getUsername() : user.getDisplayName(),
                        (first, ignored) -> first));
    }

    /** 解析单个用户主键为用户名称，查不到或系统用户统一显示“系统”。 */
    public String resolveName(Long userId) {
        if (userId == null || userId == SYSTEM_USER_ID) {
            return SYSTEM_USER_NAME;
        }
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null || user.getDisplayName() == null || user.getDisplayName().isBlank()) {
            return SYSTEM_USER_NAME;
        }
        return user.getDisplayName();
    }

    /** 新增用户。登录账号全局唯一，密码只保存 BCrypt 哈希。 */
    @Transactional(rollbackFor = Exception.class)
    public SysUserResponse create(SysUserCreateRequest request) {
        String username = request.username().trim();
        Long exists = sysUserMapper.selectCount(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        if (exists != null && exists > 0) {
            throw new IllegalArgumentException("登录账号已存在");
        }
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName().trim());
        // 显式设为普通角色，不依赖数据库 DEFAULT 'ADMIN'，避免新建账号意外成为消息兜底接收人。
        user.setRoleCode(DEFAULT_ROLE_CODE);
        user.setStatus(1);
        sysUserMapper.insert(user);
        LOGGER.info("新增用户 userId={} username={} roleCode={}", user.getId(), username, user.getRoleCode());
        return toResponse(user);
    }

    /** 修改用户名称与启用状态。禁止禁用当前登录账号，禁止禁用最后一个启用账号。 */
    @Transactional(rollbackFor = Exception.class)
    public SysUserResponse update(Long id, SysUserUpdateRequest request) {
        SysUser user = getRequired(id);
        if (Integer.valueOf(0).equals(request.status())) {
            Long currentUserId = currentUserProvider.getCurrentUserId();
            if (id.equals(currentUserId)) {
                throw new IllegalArgumentException("不能禁用当前登录账号");
            }
            if (Integer.valueOf(1).equals(user.getStatus()) && countEnabledUsers() <= 1) {
                throw new IllegalArgumentException("至少需要保留一个启用账号");
            }
        }
        user.setDisplayName(request.displayName().trim());
        user.setStatus(request.status());
        sysUserMapper.updateById(user);
        LOGGER.info("修改用户 userId={} status={}", id, request.status());
        return toResponse(user);
    }

    /** 重置用户密码，只保存 BCrypt 哈希。 */
    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long id, SysUserPasswordRequest request) {
        getRequired(id);
        SysUser user = new SysUser();
        user.setId(id);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        sysUserMapper.updateById(user);
        LOGGER.info("重置用户密码 userId={}", id);
    }

    /**
     * 修改本人密码：先用 BCrypt 校验当前密码，再保存新密码哈希。
     * 仅作用于传入的当前登录用户，接口层不接收可指定他人的用户主键。
     *
     * @param userId  当前登录用户主键
     * @param request 当前密码与新密码
     */
    @Transactional(rollbackFor = Exception.class)
    public void changePassword(Long userId, ChangePasswordRequest request) {
        SysUser user = getRequired(userId);
        if (!passwordEncoder.matches(request.oldPassword(), user.getPasswordHash())) {
            throw new IllegalArgumentException("当前密码不正确");
        }
        if (request.oldPassword().equals(request.newPassword())) {
            throw new IllegalArgumentException("新密码不能与当前密码相同");
        }
        // 用实体更新而非 update(null, wrapper)，保证自动填充更新人与更新时间。
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        sysUserMapper.updateById(user);
        LOGGER.info("修改本人密码 userId={}", userId);
    }

    /** 逻辑删除用户。禁止删除当前登录账号，禁止删除最后一个启用账号。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysUser user = getRequired(id);
        Long currentUserId = currentUserProvider.getCurrentUserId();
        if (id.equals(currentUserId)) {
            throw new IllegalArgumentException("不能删除当前登录账号");
        }
        if (Integer.valueOf(1).equals(user.getStatus()) && countEnabledUsers() <= 1) {
            throw new IllegalArgumentException("至少需要保留一个启用账号");
        }
        sysUserMapper.deleteById(id);
        LOGGER.info("删除用户 userId={} username={}", id, user.getUsername());
    }

    /** 统计启用账号数量。 */
    private long countEnabledUsers() {
        Long count = sysUserMapper.selectCount(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getStatus, 1));
        return count == null ? 0 : count;
    }

    /** 读取存在且未删除的用户，否则抛出业务异常。 */
    private SysUser getRequired(Long id) {
        SysUser user = sysUserMapper.selectById(id);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在或已删除");
        }
        return user;
    }

    /** 实体转响应，绝不携带密码哈希。 */
    private SysUserResponse toResponse(SysUser user) {
        return new SysUserResponse(user.getId(), user.getUsername(), user.getDisplayName(),
                user.getStatus(), user.getLastLoginAt(), user.getCreateTime());
    }
}
