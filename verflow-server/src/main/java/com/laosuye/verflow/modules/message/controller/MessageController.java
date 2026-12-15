package com.laosuye.verflow.modules.message.controller;

import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import com.laosuye.verflow.modules.message.dto.MessageDetailResponse;
import com.laosuye.verflow.modules.message.dto.MessageListItem;
import com.laosuye.verflow.modules.message.dto.MessageReadAllResponse;
import com.laosuye.verflow.modules.message.dto.MessageUnreadCountResponse;
import com.laosuye.verflow.modules.message.service.MessageQueryService;
import com.laosuye.verflow.modules.message.service.MessageStreamService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 站内消息中心接口。
 * 只提供「读自己的消息」与「更新自己的已读状态」，不提供发送接口——
 * 用户之间互发属于 IM 能力，会让消息中心立刻长出会话、撤回、@ 等一整套需求。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/messages")
public class MessageController {

    @Autowired
    private MessageQueryService messageQueryService;

    @Autowired
    private MessageStreamService messageStreamService;

    @Autowired
    private CurrentUserProvider currentUserProvider;

    /**
     * 实时推送当前用户的新消息。
     * 事件类型：ready 通道就绪、message 一条新消息（结构与列表项一致）；
     * 前端断线后按退避重连，重连成功时重新拉取未读数补齐断线期间的消息。
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletResponse response) {
        // 关闭反向代理缓冲，保证消息写入后即时到达浏览器
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return messageStreamService.open(currentUserProvider.getCurrentUserId());
    }

    /** 分页查询当前用户的消息，默认只看未读。 */
    @GetMapping
    public ApiResponse<PageResponse<MessageListItem>> page(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String messageType,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(messageQueryService.page(status, messageType, level, keyword, pageNo, pageSize));
    }

    /** 查询当前用户的未读消息统计，供顶部铃铛红点使用。 */
    @GetMapping("/unread-count")
    public ApiResponse<MessageUnreadCountResponse> unreadCount() {
        return ApiResponse.success(messageQueryService.unreadCount());
    }

    /** 查询消息详情，越权与不存在统一返回「消息不存在」。 */
    @GetMapping("/{id}")
    public ApiResponse<MessageDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.success(messageQueryService.detail(id));
    }

    /** 单条置为已读，幂等，重复调用不会改写首次已读时间。 */
    @PostMapping("/{id}/read")
    public ApiResponse<Void> markRead(@PathVariable Long id) {
        messageQueryService.markRead(id);
        return ApiResponse.success(null);
    }

    /** 将当前用户的未读消息批量置为已读，可按事件类型与等级限定范围。 */
    @PostMapping("/read-all")
    public ApiResponse<MessageReadAllResponse> markAllRead(
            @RequestParam(required = false) String messageType,
            @RequestParam(required = false) String level) {
        return ApiResponse.success(messageQueryService.markAllRead(messageType, level));
    }

    /** 删除自己的这条消息，只影响本人视图，不影响其他接收人。 */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        messageQueryService.delete(id);
        return ApiResponse.success(null);
    }
}
