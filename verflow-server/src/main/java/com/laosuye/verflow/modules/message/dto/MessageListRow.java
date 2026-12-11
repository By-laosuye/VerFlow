package com.laosuye.verflow.modules.message.dto;

import java.time.LocalDateTime;

/**
 * 消息列表查询结果行，与 XML 联表查询的列一一对应。
 * 仅用于承载数据库结果，对外响应会再转换为 {@link MessageListItem}，由服务端补充类型与等级的中文名称。
 *
 * @param id 消息主键
 * @param messageType 事件类型编码
 * @param level 消息等级
 * @param title 消息标题
 * @param summary 正文摘要，由 SQL 截断
 * @param businessType 业务对象类型
 * @param businessNo 业务编号快照
 * @param linkPath 站内跳转路径
 * @param readFlag 已读标记
 * @param readTime 置为已读的时间
 * @param createTime 消息创建时间
 * @author laosuye
 */
public record MessageListRow(Long id, String messageType, String level, String title, String summary,
        String businessType, String businessNo, String linkPath, Integer readFlag, LocalDateTime readTime,
        LocalDateTime createTime) {
}
