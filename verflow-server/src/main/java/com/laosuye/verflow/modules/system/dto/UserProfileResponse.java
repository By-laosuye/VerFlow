package com.laosuye.verflow.modules.system.dto;

/**
 * 当前已认证用户的最小公开信息。
 *
 * @author laosuye
 */
public record UserProfileResponse(Long userId, String displayName) {
}
