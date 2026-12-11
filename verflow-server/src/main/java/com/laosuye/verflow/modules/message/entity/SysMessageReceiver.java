package com.laosuye.verflow.modules.message.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 消息接收关系实体。承载每个接收人独立的已读状态；
 * 用户删除消息时只对本记录做逻辑删除，不影响其他接收人，也不删消息主体。
 *
 * @author laosuye
 */
@TableName("sys_message_receiver")
@Data
public class SysMessageReceiver extends BaseModel {

    /** 关联的消息主体主键。 */
    @TableField("message_id")
    private Long messageId;

    /** 接收人用户主键。 */
    @TableField("receiver_user_id")
    private Long receiverUserId;

    /** 接收人显示名快照，用户改名或停用后历史消息仍可读。 */
    @TableField("receiver_name")
    private String receiverName;

    /** 已读标记：0-未读，1-已读。 */
    @TableField("read_flag")
    private Integer readFlag;

    /** 首次置为已读的时间，重复置位不改写。 */
    @TableField("read_time")
    private LocalDateTime readTime;
}
