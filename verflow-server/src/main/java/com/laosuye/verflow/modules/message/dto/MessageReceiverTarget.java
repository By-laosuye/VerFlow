package com.laosuye.verflow.modules.message.dto;

/**
 * 消息接收人快照。渠道只使用这里的用户主键与显示名，
 * 不允许自行读取用户表或业务表，保证外部渠道实现可以独立测试。
 *
 * @param userId 接收人用户主键
 * @param displayName 接收人显示名快照
 * @author laosuye
 */
public record MessageReceiverTarget(Long userId, String displayName) {
}
