package com.laosuye.verflow.modules.message.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 站内消息主体实体。一条业务事件只保留一条消息，与接收人无关；
 * 已读状态不放在这里，而是挂在接收关系上，保证多人接收互不影响。
 *
 * @author laosuye
 */
@TableName("sys_message")
@Data
public class SysMessage extends BaseModel {

    /** 事件类型编码，取值见 MessageType。 */
    @TableField("message_type")
    private String messageType;

    /** 消息等级：INFO / WARN / ERROR。 */
    @TableField("event_level")
    private String eventLevel;

    /** 消息标题，渲染后固定。 */
    @TableField("title")
    private String title;

    /** 消息正文，已脱敏。 */
    @TableField("content")
    private String content;

    /** 业务对象类型编码，取值见 MessageBusinessType。 */
    @TableField("business_type")
    private String businessType;

    /** 业务对象主键。 */
    @TableField("business_id")
    private Long businessId;

    /** 业务编号快照：发布版本号、构建任务号或执行编号。 */
    @TableField("business_no")
    private String businessNo;

    /** 站内跳转路径，由服务端渲染器生成。 */
    @TableField("link_path")
    private String linkPath;

    /** 幂等键，唯一索引拦截重复投递。 */
    @TableField("dedup_key")
    private String dedupKey;

    /** 消息来源：SYSTEM-任务终态，USER-用户主动触发。 */
    @TableField("source")
    private String source;
}
