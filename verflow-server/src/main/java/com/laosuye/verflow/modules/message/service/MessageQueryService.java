package com.laosuye.verflow.modules.message.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import com.laosuye.verflow.modules.message.dto.MessageDetailResponse;
import com.laosuye.verflow.modules.message.dto.MessageListItem;
import com.laosuye.verflow.modules.message.dto.MessageListQuery;
import com.laosuye.verflow.modules.message.dto.MessageListRow;
import com.laosuye.verflow.modules.message.dto.MessageReadAllResponse;
import com.laosuye.verflow.modules.message.dto.MessageTypeCountRow;
import com.laosuye.verflow.modules.message.dto.MessageUnreadCountResponse;
import com.laosuye.verflow.modules.message.entity.SysMessage;
import com.laosuye.verflow.modules.message.entity.SysMessageReceiver;
import com.laosuye.verflow.modules.message.enums.MessageBusinessType;
import com.laosuye.verflow.modules.message.enums.MessageLevel;
import com.laosuye.verflow.modules.message.enums.MessageType;
import com.laosuye.verflow.modules.message.mapper.SysMessageMapper;
import com.laosuye.verflow.modules.message.mapper.SysMessageReceiverMapper;
import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 消息查询与状态更新服务。
 * <p>
 * 接收人条件一律取自登录态，不接受前端传 userId；查不到或不属于当前用户统一返回「消息不存在」，
 * 不区分 403 与 404，避免通过错误码判断他人消息是否存在。
 *
 * @author laosuye
 */
@Service
public class MessageQueryService {

    /** 关键字最大长度。 */
    private static final int KEYWORD_MAX_LENGTH = 64;

    @Resource
    private SysMessageMapper messageMapper;

    @Resource
    private SysMessageReceiverMapper messageReceiverMapper;

    @Autowired
    private CurrentUserProvider currentUserProvider;

    /**
     * 分页查询当前用户的消息。
     *
     * @param status 已读状态：UNREAD-未读、READ-已读、ALL-全部，默认 UNREAD
     * @param messageType 事件类型编码，空表示不限
     * @param level 消息等级，空表示不限
     * @param keyword 标题与业务编号关键字，空表示不限
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页数量
     * @return 消息列表分页结果
     */
    public PageResponse<MessageListItem> page(String status, String messageType, String level, String keyword,
            long pageNo, long pageSize) {
        MessageListQuery query = new MessageListQuery(currentUserProvider.getCurrentUserId(),
                parseReadFlag(status), normalizeType(messageType), normalizeLevel(level),
                normalizeKeyword(keyword));
        Page<MessageListRow> page = new Page<>(pageNo, pageSize);
        IPage<MessageListRow> result = messageMapper.selectPageByReceiver(page, query);
        List<MessageListItem> records = result.getRecords().stream().map(this::toListItem).toList();
        return new PageResponse<>(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 查询消息详情。必须带接收人条件，查不到统一按「消息不存在」处理。
     *
     * @param messageId 消息主体主键
     * @return 消息详情
     */
    public MessageDetailResponse detail(Long messageId) {
        SysMessageReceiver relation = getOwnRelation(messageId);
        SysMessage message = messageMapper.selectById(relation.getMessageId());
        if (message == null) {
            throw new IllegalArgumentException("消息不存在或已删除");
        }
        MessageType type = MessageType.of(message.getMessageType());
        return new MessageDetailResponse(message.getId(), message.getMessageType(),
                type == null ? message.getMessageType() : type.getLabel(),
                message.getEventLevel(), MessageLevel.labelOf(message.getEventLevel()), message.getTitle(),
                message.getContent(), message.getBusinessType(), businessTypeLabel(message.getBusinessType()),
                message.getBusinessId(), message.getBusinessNo(), message.getLinkPath(),
                relation.getReceiverName(), relation.getReadFlag(), relation.getReadTime(),
                message.getCreateTime());
    }

    /**
     * 统计当前用户的未读消息。
     *
     * @return 未读总数与按事件类型分组数量
     */
    public MessageUnreadCountResponse unreadCount() {
        List<MessageTypeCountRow> rows = messageMapper.countUnreadByType(currentUserProvider.getCurrentUserId());
        List<MessageUnreadCountResponse.TypeUnread> byType = rows.stream()
                .map(row -> new MessageUnreadCountResponse.TypeUnread(row.messageType(),
                        MessageType.labelOf(row.messageType()), row.messageCount()))
                .toList();
        long total = rows.stream().mapToLong(MessageTypeCountRow::messageCount).sum();
        return new MessageUnreadCountResponse(total, byType);
    }

    /**
     * 单条置为已读。幂等：已读消息重复调用返回成功，不会改写首次已读时间。
     *
     * @param messageId 消息主体主键
     */
    public void markRead(Long messageId) {
        SysMessageReceiver relation = getOwnRelation(messageId);
        if (Integer.valueOf(1).equals(relation.getReadFlag())) {
            return;
        }
        SysMessageReceiver update = new SysMessageReceiver();
        update.setReadFlag(1);
        update.setReadTime(LocalDateTime.now());
        messageReceiverMapper.update(update, Wrappers.<SysMessageReceiver>lambdaUpdate()
                .eq(SysMessageReceiver::getId, relation.getId())
                .eq(SysMessageReceiver::getReadFlag, 0));
    }

    /**
     * 将当前用户的未读消息批量置为已读，可按事件类型与等级限定范围。
     *
     * @param messageType 事件类型编码，空表示不限
     * @param level 消息等级，空表示不限
     * @return 实际置为已读的数量
     */
    public MessageReadAllResponse markAllRead(String messageType, String level) {
        int affected = messageReceiverMapper.markReadAll(currentUserProvider.getCurrentUserId(),
                normalizeType(messageType), normalizeLevel(level));
        return new MessageReadAllResponse(affected);
    }

    /**
     * 删除当前用户的这条消息。只对接收关系做逻辑删除，不影响其他接收人与消息主体。
     *
     * @param messageId 消息主体主键
     */
    public void delete(Long messageId) {
        SysMessageReceiver relation = getOwnRelation(messageId);
        messageReceiverMapper.deleteById(relation.getId());
    }

    /**
     * 查询当前用户与该消息的接收关系。不存在时抛出「消息不存在」，
     * 这样即使传入他人的消息主键也只会得到与不存在相同的响应。
     */
    private SysMessageReceiver getOwnRelation(Long messageId) {
        if (messageId == null) {
            throw new IllegalArgumentException("消息不存在或已删除");
        }
        SysMessageReceiver relation = messageReceiverMapper.selectOne(Wrappers.<SysMessageReceiver>lambdaQuery()
                .eq(SysMessageReceiver::getMessageId, messageId)
                .eq(SysMessageReceiver::getReceiverUserId, currentUserProvider.getCurrentUserId()));
        if (relation == null) {
            throw new IllegalArgumentException("消息不存在或已删除");
        }
        return relation;
    }

    /** 列表行转换为响应项，补充事件类型与等级的中文名称。 */
    private MessageListItem toListItem(MessageListRow row) {
        return new MessageListItem(row.id(), row.messageType(), MessageType.labelOf(row.messageType()), row.level(),
                MessageLevel.labelOf(row.level()), row.title(), row.summary(), row.businessType(),
                row.businessNo(), row.linkPath(), row.readFlag(), row.readTime(), row.createTime());
    }

    /** 业务类型中文名称，未知编码原样返回，避免历史数据展示为空白。 */
    private String businessTypeLabel(String businessType) {
        if (businessType == null || businessType.isBlank()) {
            return null;
        }
        for (MessageBusinessType type : MessageBusinessType.values()) {
            if (type.name().equals(businessType)) {
                return type.getLabel();
            }
        }
        return businessType;
    }

    /** 解析已读状态：默认只看未读，ALL 表示不限。 */
    private Integer parseReadFlag(String status) {
        if (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)) {
            return null;
        }
        if ("UNREAD".equalsIgnoreCase(status)) {
            return 0;
        }
        if ("READ".equalsIgnoreCase(status)) {
            return 1;
        }
        throw new IllegalArgumentException("消息状态只能是 UNREAD、READ 或 ALL");
    }

    /** 校验并归一化事件类型编码，未知类型直接拒绝，避免脏条件进入 SQL。 */
    private String normalizeType(String messageType) {
        if (messageType == null || messageType.isBlank()) {
            return null;
        }
        MessageType type = MessageType.of(messageType.trim());
        if (type == null) {
            throw new IllegalArgumentException("未知的消息类型：" + messageType);
        }
        return type.name();
    }

    /** 校验并归一化消息等级。 */
    private String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            return null;
        }
        try {
            return MessageLevel.valueOf(level.trim().toUpperCase()).name();
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("未知的消息等级：" + level);
        }
    }

    /** 关键字归一化：去除首尾空白并限制长度，空白视为不过滤。 */
    private String normalizeKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String trimmed = keyword.trim();
        return trimmed.length() <= KEYWORD_MAX_LENGTH ? trimmed
                : trimmed.substring(0, KEYWORD_MAX_LENGTH);
    }
}
