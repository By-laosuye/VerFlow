package com.laosuye.verflow.modules.message.dto;

import java.time.LocalDateTime;

/**
 * 消息列表项。只给摘要，正文全文在详情接口返回，避免列表一次传输大量文本。
 *
 * @param id 消息主键
 * @param messageType 事件类型编码
 * @param typeLabel 事件类型中文名称
 * @param level 消息等级
 * @param levelLabel 消息等级中文名称
 * @param title 消息标题
 * @param summary 正文摘要，最多 120 字
 * @param businessType 业务对象类型
 * @param businessNo 业务编号快照
 * @param linkPath 站内跳转路径，前端跳转前仍需做前缀校验
 * @param readFlag 已读标记：0-未读，1-已读
 * @param readTime 置为已读的时间
 * @param createTime 消息创建时间
 * @author laosuye
 */
public record MessageListItem(Long id, String messageType, String typeLabel, String level, String levelLabel,
        String title, String summary, String businessType, String businessNo, String linkPath, Integer readFlag,
        LocalDateTime readTime, LocalDateTime createTime) {
}
