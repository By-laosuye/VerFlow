package com.laosuye.verflow.modules.message.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.modules.message.dto.MessageListQuery;
import com.laosuye.verflow.modules.message.dto.MessageListRow;
import com.laosuye.verflow.modules.message.dto.MessageTypeCountRow;
import com.laosuye.verflow.modules.message.entity.SysMessage;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * 站内消息主体数据访问接口。单表读写使用 BaseMapper，
 * 与接收关系联表的列表分页与未读分组统计在 XML 中维护。
 *
 * @author laosuye
 */
public interface SysMessageMapper extends BaseMapper<SysMessage> {

    /**
     * 按接收人分页查询消息列表，已读状态取自接收关系。
     *
     * @param page 分页参数
     * @param query 查询条件，接收人条件由服务端填充
     * @return 消息列表分页结果
     */
    IPage<MessageListRow> selectPageByReceiver(Page<MessageListRow> page,
            @Param("query") MessageListQuery query);

    /**
     * 统计指定接收人各事件类型的未读消息数量。
     *
     * @param receiverUserId 接收人用户主键
     * @return 按事件类型分组的未读数量
     */
    List<MessageTypeCountRow> countUnreadByType(@Param("receiverUserId") Long receiverUserId);
}
