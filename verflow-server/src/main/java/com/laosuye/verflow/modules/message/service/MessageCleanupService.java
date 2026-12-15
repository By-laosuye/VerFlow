package com.laosuye.verflow.modules.message.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.message.entity.SysMessage;
import com.laosuye.verflow.modules.message.entity.SysMessageReceiver;
import com.laosuye.verflow.modules.message.enums.MessageBusinessType;
import com.laosuye.verflow.modules.message.mapper.SysMessageMapper;
import com.laosuye.verflow.modules.message.mapper.SysMessageReceiverMapper;
import jakarta.annotation.Resource;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务对象删除后的消息清理服务。
 * <p>
 * 消息中心的消息都带 business_type 与 business_id,点开后会跳回业务页面。
 * 业务对象被删除后如果消息还留着,点进去只能得到「记录不存在」,所以删除业务对象时
 * 必须把消息主体与全部接收关系一并逻辑删除,而不仅是当前用户的那条接收关系。
 *
 * @author laosuye
 */
@Service
public class MessageCleanupService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MessageCleanupService.class);

    @Resource
    private SysMessageMapper messageMapper;

    @Resource
    private SysMessageReceiverMapper messageReceiverMapper;

    /**
     * 删除指定业务对象关联的全部消息及其接收关系。
     * <p>
     * 同时按业务主键与业务编号匹配:不同事件的业务主键含义并不统一,
     * 例如打包消息记录的是应用主键、编号才是任务号,用业务编号兜底可以避免漏删或误删。
     * 两个参数至少要有一个非空,只按其中一个匹配时传另一个为 null 即可。
     *
     * @param businessType 业务对象类型,为空时不做任何处理
     * @param businessId 业务对象主键,可为空
     * @param businessNo 业务编号,可为空
     * @return 本次删除的消息条数
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteByBusiness(MessageBusinessType businessType, Long businessId, String businessNo) {
        boolean hasBusinessId = businessId != null;
        boolean hasBusinessNo = businessNo != null && !businessNo.isBlank();
        if (businessType == null || (!hasBusinessId && !hasBusinessNo)) {
            return 0;
        }
        LambdaQueryWrapper<SysMessage> query = Wrappers.<SysMessage>lambdaQuery()
                .eq(SysMessage::getBusinessType, businessType.name());
        query.and(wrapper -> {
            if (hasBusinessId && hasBusinessNo) {
                wrapper.eq(SysMessage::getBusinessId, businessId).or().eq(SysMessage::getBusinessNo, businessNo);
            } else if (hasBusinessId) {
                wrapper.eq(SysMessage::getBusinessId, businessId);
            } else {
                wrapper.eq(SysMessage::getBusinessNo, businessNo);
            }
        });
        List<SysMessage> messages = messageMapper.selectList(query);
        if (messages.isEmpty()) {
            return 0;
        }
        List<Long> messageIds = messages.stream().map(SysMessage::getId).toList();
        // 先删接收关系再删消息主体:接收关系是消息的从属数据,反过来删会留下无主关系
        messageReceiverMapper.delete(Wrappers.<SysMessageReceiver>lambdaQuery()
                .in(SysMessageReceiver::getMessageId, messageIds));
        messageMapper.delete(Wrappers.<SysMessage>lambdaQuery()
                .in(SysMessage::getId, messageIds));
        LOGGER.info("清理业务对象关联消息 businessType={} businessId={} businessNo={} count={}",
                businessType, businessId, businessNo, messageIds.size());
        return messageIds.size();
    }
}
