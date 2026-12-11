package com.laosuye.verflow.modules.message.dto;

/**
 * 单个渠道的投递结果。三态语义与设计文档一致：
 * SENT 已送达、SKIPPED 渠道关闭或不支持该消息、FAILED 送达失败并带原因。
 *
 * @param channelCode 渠道编码
 * @param status 投递状态
 * @param reason 跳过或失败原因，成功时为空
 * @author laosuye
 */
public record ChannelSendResult(String channelCode, Status status, String reason) {

    /**
     * 投递状态。
     */
    public enum Status {
        /** 已送达。 */
        SENT,
        /** 渠道关闭或该等级不走此渠道，未产生任何写入。 */
        SKIPPED,
        /** 送达失败，业务侧不感知。 */
        FAILED
    }

    public static ChannelSendResult sent(String channelCode) {
        return new ChannelSendResult(channelCode, Status.SENT, null);
    }

    public static ChannelSendResult skipped(String channelCode, String reason) {
        return new ChannelSendResult(channelCode, Status.SKIPPED, reason);
    }

    public static ChannelSendResult failed(String channelCode, String reason) {
        return new ChannelSendResult(channelCode, Status.FAILED, reason);
    }

    /** 是否送达成功。 */
    public boolean isSent() {
        return status == Status.SENT;
    }
}
