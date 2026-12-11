package com.laosuye.verflow.modules.message.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.message.dto.MessageReceiverTarget;
import com.laosuye.verflow.modules.system.entity.SysUser;
import com.laosuye.verflow.modules.system.mapper.SysUserMapper;
import jakarta.annotation.Resource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 消息接收人解析器，是「消息发给谁」的唯一决策点。
 * 首期规则刻意做窄：业务记录创建人 + 所有启用的管理员，按用户主键去重。
 * 后续要做按应用、环境、等级订阅时，只替换本实现，分发器与渠道都不用改。
 *
 * @author laosuye
 */
@Component
public class MessageReceiverResolver {

    private static final Logger LOGGER = LoggerFactory.getLogger(MessageReceiverResolver.class);

    /** 系统用户主键，不能作为接收人。 */
    private static final Long SYSTEM_USER_ID = 0L;

    /** 管理员角色编码，与 sys_user.role_code 默认值一致。 */
    private static final String ADMIN_ROLE_CODE = "ADMIN";

    /** 用户已被删除或查不到时的兜底显示名。 */
    private static final String UNKNOWN_USER_NAME = "已删除用户";

    @Resource
    private SysUserMapper sysUserMapper;

    /**
     * 解析一条消息的接收人。
     * 创建人即使已停用也保留接收关系，保证历史可读；管理员从角色推导，避免配置与账号两边不一致。
     *
     * @param creatorUserId 业务记录创建人主键，可为空
     * @return 去重后的接收人列表，创建人排在最前
     */
    public List<MessageReceiverTarget> resolve(Long creatorUserId) {
        Map<Long, MessageReceiverTarget> targets = new LinkedHashMap<>();
        if (creatorUserId != null && !SYSTEM_USER_ID.equals(creatorUserId)) {
            targets.put(creatorUserId, new MessageReceiverTarget(creatorUserId, resolveCreatorName(creatorUserId)));
        }
        List<SysUser> admins = sysUserMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getRoleCode, ADMIN_ROLE_CODE)
                .eq(SysUser::getStatus, 1)
                .orderByAsc(SysUser::getId));
        for (SysUser admin : admins) {
            targets.putIfAbsent(admin.getId(), new MessageReceiverTarget(admin.getId(), displayNameOf(admin)));
        }
        if (targets.isEmpty()) {
            LOGGER.warn("消息没有可用接收人，将只落库消息主体 creatorUserId={}", creatorUserId);
        }
        return List.copyOf(targets.values());
    }

    /** 解析创建人显示名；用户记录已删除时仍写接收关系，用固定文案保证历史消息可读。 */
    private String resolveCreatorName(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        return user == null ? UNKNOWN_USER_NAME : displayNameOf(user);
    }

    /** 显示名优先取展示名，其次取登录账号，最后用主键兜底。 */
    private String displayNameOf(SysUser user) {
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) {
            return user.getDisplayName();
        }
        if (user.getUsername() != null && !user.getUsername().isBlank()) {
            return user.getUsername();
        }
        return "用户" + user.getId();
    }
}
