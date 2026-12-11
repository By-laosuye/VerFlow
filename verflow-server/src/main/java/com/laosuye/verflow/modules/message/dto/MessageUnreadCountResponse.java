package com.laosuye.verflow.modules.message.dto;

import java.util.List;

/**
 * 未读消息统计。total 用于顶部铃铛红点，byType 供后续按类型分类展示，
 * 首期前端只消费 total，保留 byType 是为了避免以后改接口结构。
 *
 * @param total 未读消息总数
 * @param byType 按事件类型分组的未读数量
 * @author laosuye
 */
public record MessageUnreadCountResponse(long total, List<TypeUnread> byType) {

    /**
     * 单个事件类型的未读数量。
     *
     * @param messageType 事件类型编码
     * @param typeLabel 事件类型中文名称
     * @param count 未读数量
     */
    public record TypeUnread(String messageType, String typeLabel, long count) {
    }
}
