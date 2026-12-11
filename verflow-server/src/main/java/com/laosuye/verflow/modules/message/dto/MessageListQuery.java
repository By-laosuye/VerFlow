package com.laosuye.verflow.modules.message.dto;

/**
 * 消息列表查询条件。readFlag 为 null 表示不限已读状态；
 * 接收人条件由服务端从登录态填充，不接受前端传入。
 *
 * @param receiverUserId 接收人用户主键
 * @param readFlag 已读标记：0-未读，1-已读，null-全部
 * @param messageType 事件类型编码，空表示不限
 * @param level 消息等级，空表示不限
 * @param keyword 标题与业务编号的模糊匹配关键字，空表示不限
 * @author laosuye
 */
public record MessageListQuery(Long receiverUserId, Integer readFlag, String messageType, String level,
        String keyword) {
}
