package com.laosuye.verflow.modules.message.dto;

import com.laosuye.verflow.modules.message.enums.MessageBusinessType;
import com.laosuye.verflow.modules.message.enums.MessageType;

/**
 * 消息投递命令，是业务层与消息中心之间唯一的输入契约。
 * 业务层只负责填写事件类型、业务标识与渲染参数，不拼文案、不查用户、不写库；
 * 标题、正文与跳转路径统一由 {@code MessageTemplateRenderer} 渲染。
 *
 * @param type 事件类型
 * @param businessType 业务对象类型，为空时按事件类型的默认业务对象处理
 * @param dedupKey 幂等键，同一事件重复投递只会落一条消息
 * @param businessId 业务对象主键，发布申请主键或打包任务所属应用主键
 * @param businessNo 业务编号快照：发布版本号、执行编号或构建任务号
 * @param creatorUserId 业务记录创建人用户主键，作为首选接收人
 * @param applicationId 应用主键，构建类消息用于跳转定位
 * @param applicationName 应用名称，用于渲染标题
 * @param environmentName 环境名称，用于渲染标题
 * @param versionNo 发布版本号，构建类消息为空
 * @param durationSeconds 执行耗时，单位秒
 * @param totalCount 本次涉及总数：发布为主机台数，脚本为应执行条数
 * @param failedCount 失败数量：失败主机台数或失败脚本条数
 * @param failureHostId 首台失败主机的物理主机主键，用于失败消息直达失败位置
 * @param failureSummary 失败摘要，已脱敏，最多保留 200 字
 * @author laosuye
 */
public record MessageCommand(MessageType type, MessageBusinessType businessType, String dedupKey, Long businessId,
        String businessNo, Long creatorUserId, Long applicationId, String applicationName, String environmentName,
        String versionNo, Integer durationSeconds, Integer totalCount, Integer failedCount, Long failureHostId,
        String failureSummary) {

    /**
     * 事件类型与幂等键是消息落库的最低要求，缺失时直接在构造阶段失败；
     * 未显式指定业务对象类型时，取事件类型的默认值，发布类消息因此不需要重复填写。
     */
    public MessageCommand {
        if (type == null) {
            throw new IllegalArgumentException("消息事件类型不能为空");
        }
        if (dedupKey == null || dedupKey.isBlank()) {
            throw new IllegalArgumentException("消息幂等键不能为空");
        }
        if (businessType == null) {
            businessType = type.getBusinessType();
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * 命令构造器。字段较多，用构造器而不是全参构造，避免调用处参数错位。
     *
     * @author laosuye
     */
    public static final class Builder {

        private MessageType type;
        private MessageBusinessType businessType;
        private String dedupKey;
        private Long businessId;
        private String businessNo;
        private Long creatorUserId;
        private Long applicationId;
        private String applicationName;
        private String environmentName;
        private String versionNo;
        private Integer durationSeconds;
        private Integer totalCount;
        private Integer failedCount;
        private Long failureHostId;
        private String failureSummary;

        public Builder type(MessageType type) {
            this.type = type;
            return this;
        }

        public Builder businessType(MessageBusinessType businessType) {
            this.businessType = businessType;
            return this;
        }

        public Builder dedupKey(String dedupKey) {
            this.dedupKey = dedupKey;
            return this;
        }

        public Builder businessId(Long businessId) {
            this.businessId = businessId;
            return this;
        }

        public Builder businessNo(String businessNo) {
            this.businessNo = businessNo;
            return this;
        }

        public Builder creatorUserId(Long creatorUserId) {
            this.creatorUserId = creatorUserId;
            return this;
        }

        public Builder applicationId(Long applicationId) {
            this.applicationId = applicationId;
            return this;
        }

        public Builder applicationName(String applicationName) {
            this.applicationName = applicationName;
            return this;
        }

        public Builder environmentName(String environmentName) {
            this.environmentName = environmentName;
            return this;
        }

        public Builder versionNo(String versionNo) {
            this.versionNo = versionNo;
            return this;
        }

        public Builder durationSeconds(Integer durationSeconds) {
            this.durationSeconds = durationSeconds;
            return this;
        }

        public Builder totalCount(Integer totalCount) {
            this.totalCount = totalCount;
            return this;
        }

        public Builder failedCount(Integer failedCount) {
            this.failedCount = failedCount;
            return this;
        }

        public Builder failureHostId(Long failureHostId) {
            this.failureHostId = failureHostId;
            return this;
        }

        public Builder failureSummary(String failureSummary) {
            this.failureSummary = failureSummary;
            return this;
        }

        public MessageCommand build() {
            return new MessageCommand(type, businessType, dedupKey, businessId, businessNo, creatorUserId,
                    applicationId, applicationName, environmentName, versionNo, durationSeconds, totalCount,
                    failedCount, failureHostId, failureSummary);
        }
    }
}
