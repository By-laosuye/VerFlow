package com.laosuye.verflow.modules.message.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.laosuye.verflow.modules.message.entity.SysMessageReceiver;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * 消息接收关系数据访问接口。接收关系是本模块唯一承载已读状态的地方，
 * 用户删除消息只对这里做逻辑删除，不触碰消息主体。
 *
 * @author laosuye
 */
public interface SysMessageReceiverMapper extends BaseMapper<SysMessageReceiver> {

    /**
     * 批量写入接收关系。依赖唯一索引 (message_id, receiver_user_id) 保证幂等：
     * 已存在的接收关系不重复插入，也不改写已读状态，因此重复投递与失败重试都是安全的。
     *
     * @param receivers 接收关系列表
     * @return 实际新增的关系数量，重复记录不计入
     */
    int insertBatchIgnoreDuplicate(@Param("receivers") List<SysMessageReceiver> receivers);

    /**
     * 将指定接收人的未读消息批量置为已读，可按事件类型与等级限定范围。
     * 只更新 read_flag=0 的关系，已读消息的 read_time 不会被改写。
     *
     * @param receiverUserId 接收人用户主键
     * @param messageType 事件类型编码，为空表示不限
     * @param level 消息等级，为空表示不限
     * @return 实际由未读变为已读的数量
     */
    int markReadAll(@Param("receiverUserId") Long receiverUserId, @Param("messageType") String messageType,
            @Param("level") String level);
}
