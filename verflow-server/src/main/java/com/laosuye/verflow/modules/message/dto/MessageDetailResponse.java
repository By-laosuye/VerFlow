package com.laosuye.verflow.modules.message.dto;

import java.time.LocalDateTime;

/**
 * 消息详情。在列表项之外补充正文全文、业务主键与接收人名称，供消息中心详情区展示。
 *
 * @param id 消息主键
 * @param messageType 事件类型编码
 * @param typeLabel 事件类型中文名称
 * @param level 消息等级
 * @param levelLabel 消息等级中文名称
 * @param title 消息标题
 * @param content 消息正文全文，已脱敏
 * @param businessType 业务对象类型
 * @param businessTypeLabel 业务对象类型中文名称
 * @param businessId 业务对象主键
 * @param businessNo 业务编号快照
 * @param linkPath 站内跳转路径
 * @param receiverName 接收人显示名快照
 * @param readFlag 已读标记
 * @param readTime 置为已读的时间
 * @param createTime 消息创建时间
 * @author laosuye
 */
public record MessageDetailResponse(Long id, String messageType, String typeLabel, String level, String levelLabel,
        String title, String content, String businessType, String businessTypeLabel, Long businessId,
        String businessNo, String linkPath, String receiverName, Integer readFlag, LocalDateTime readTime,
        LocalDateTime createTime) {
}
