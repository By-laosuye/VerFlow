package com.laosuye.verflow.modules.system.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.system.dto.OperationLogDetailResponse;
import com.laosuye.verflow.modules.system.dto.OperationLogResponse;
import com.laosuye.verflow.modules.system.entity.SysOperationLog;
import com.laosuye.verflow.modules.system.mapper.SysOperationLogMapper;
import jakarta.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 操作日志服务。日志写入用独立事务，业务回滚不会连带丢失日志；日志写入失败只告警，不阻断业务。
 *
 * @author laosuye
 */
@Service
public class OperationLogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OperationLogService.class);

    /** 系统自动动作的操作人主键。 */
    private static final Long SYSTEM_USER_ID = 0L;

    /** 系统自动动作的操作人显示名。 */
    private static final String SYSTEM_USER_NAME = "系统";

    @Resource
    private SysOperationLogMapper operationLogMapper;

    /**
     * 独立事务写入单条日志。切面在业务方法返回或抛异常后调用本方法，
     * REQUIRES_NEW 保证业务事务回滚时日志仍然保留。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void record(SysOperationLog log) {
        operationLogMapper.insert(log);
    }

    /**
     * 记录系统自动动作（异步发布成功/失败/超时、重启恢复等）。操作人固定为「系统」。
     * 调用方处于异步线程，本方法自成事务（REQUIRES_NEW），与业务事务隔离；
     * 直接调用 Mapper 以避免同类内部调用 record() 绕过事务代理。写入失败只告警不影响任务流转。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void recordSystem(String module, OperationType type, String desc,
            String targetType, String targetId, String targetName, String detail) {
        try {
            SysOperationLog log = new SysOperationLog();
            log.setOperationTime(LocalDateTime.now());
            log.setOperatorUserId(SYSTEM_USER_ID);
            log.setOperatorName(SYSTEM_USER_NAME);
            log.setModule(module);
            log.setOperationType(type.name());
            log.setOperationDesc(desc);
            log.setTargetType(targetType);
            log.setTargetId(targetId);
            log.setTargetName(targetName);
            log.setDetail(detail);
            log.setRequestMethod("SYSTEM");
            log.setStatus("SUCCESS");
            operationLogMapper.insert(log);
        } catch (Exception exception) {
            LOGGER.warn("系统操作日志写入失败 module={} desc={} targetId={} error={}",
                    module, desc, targetId, exception.getMessage());
        }
    }

    /**
     * 分页查询操作日志。时间范围缺省为最近 7 天，避免无约束全表扫描；
     * keyword 同时匹配动作描述与目标名称。
     */
    public PageResponse<OperationLogResponse> page(String startTime, String endTime,
            Long operatorUserId, String operatorName, String module, String operationType,
            String targetType, String targetId, String keyword, String status,
            long pageNo, long pageSize) {
        LocalDateTime start = parseStartTime(startTime, endTime);
        LocalDateTime end = parseEndTime(startTime, endTime);
        // 先规范化再传入条件构造器：MyBatis-Plus 的 like(condition, ...) 会先求值参数，
        // 直接写 operatorName.trim() 在 operatorName 为 null 时会触发 NPE。
        String normalizedOperatorName = operatorName == null ? null : operatorName.trim();

        Page<SysOperationLog> page = new Page<>(pageNo, pageSize);
        IPage<SysOperationLog> result = operationLogMapper.selectPage(page,
                Wrappers.<SysOperationLog>lambdaQuery()
                        .ge(start != null, SysOperationLog::getOperationTime, start)
                        .le(end != null, SysOperationLog::getOperationTime, end)
                        .eq(operatorUserId != null, SysOperationLog::getOperatorUserId, operatorUserId)
                        .like(hasText(normalizedOperatorName), SysOperationLog::getOperatorName, normalizedOperatorName)
                        .eq(hasText(module), SysOperationLog::getModule, module)
                        .eq(hasText(operationType), SysOperationLog::getOperationType, operationType)
                        .eq(hasText(targetType), SysOperationLog::getTargetType, targetType)
                        .eq(hasText(targetId), SysOperationLog::getTargetId, targetId)
                        .eq(hasText(status), SysOperationLog::getStatus, status)
                        .and(hasText(keyword), wrapper -> wrapper
                                .like(SysOperationLog::getOperationDesc, keyword)
                                .or()
                                .like(SysOperationLog::getTargetName, keyword))
                        .orderByDesc(SysOperationLog::getOperationTime)
                        .orderByDesc(SysOperationLog::getId));

        List<OperationLogResponse> records = result.getRecords().stream().map(this::toResponse).toList();
        return new PageResponse<>(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 按主键查询日志详情。 */
    public OperationLogDetailResponse detail(Long id) {
        SysOperationLog log = operationLogMapper.selectById(id);
        if (log == null) {
            throw new IllegalArgumentException("操作日志不存在");
        }
        return OperationLogDetailResponse.from(log);
    }

    /** 列表项转换，剔除 detail 字段。 */
    private OperationLogResponse toResponse(SysOperationLog log) {
        return new OperationLogResponse(
                log.getId(), log.getOperationTime(), log.getOperatorUserId(), log.getOperatorName(),
                log.getModule(), log.getOperationType(), log.getOperationDesc(), log.getTargetType(),
                log.getTargetId(), log.getTargetName(), log.getStatus(), log.getDurationMs(), log.getIp());
    }

    /** 起始时间：优先取入参；仅有结束时间时不限起始；都没有则默认最近 7 天。 */
    private LocalDateTime parseStartTime(String startTime, String endTime) {
        if (hasText(startTime)) {
            return parseDateTime(startTime, true);
        }
        if (hasText(endTime)) {
            return null;
        }
        return LocalDate.now().minusDays(7).atStartOfDay();
    }

    /** 结束时间：优先取入参；仅有起始时间时不限结束；都没有则取今日结束。 */
    private LocalDateTime parseEndTime(String startTime, String endTime) {
        if (hasText(endTime)) {
            return parseDateTime(endTime, false);
        }
        if (hasText(startTime)) {
            return null;
        }
        return LocalDateTime.of(LocalDate.now(), LocalTime.MAX);
    }

    /** 兼容 yyyy-MM-dd、yyyy-MM-dd HH:mm:ss 与 ISO_LOCAL_DATE_TIME 三种格式。 */
    private LocalDateTime parseDateTime(String value, boolean startOfDay) {
        String text = value.trim();
        try {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (DateTimeParseException ignored) {
            // 继续尝试仅日期格式
        }
        try {
            LocalDate date = LocalDate.parse(text);
            return startOfDay ? date.atStartOfDay() : LocalDateTime.of(date, LocalTime.MAX);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("时间格式无效，应为 yyyy-MM-dd 或 yyyy-MM-dd HH:mm:ss");
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
