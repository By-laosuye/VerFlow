package com.laosuye.verflow.modules.message.dto;

/**
 * 批量置已读结果，affected 为本次实际由未读变为已读的消息数量。
 * 范围内没有未读消息时返回 0，属于正常结果而不是错误。
 *
 * @param affected 本次置为已读的消息数量
 * @author laosuye
 */
public record MessageReadAllResponse(int affected) {
}
