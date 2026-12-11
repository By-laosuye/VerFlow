package com.laosuye.verflow.modules.message.dto;

/**
 * 按事件类型统计的未读数量行，与 XML 分组查询列一一对应。
 *
 * @param messageType 事件类型编码
 * @param messageCount 未读数量
 * @author laosuye
 */
public record MessageTypeCountRow(String messageType, long messageCount) {
}
