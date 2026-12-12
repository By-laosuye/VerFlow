package com.laosuye.verflow.modules.scheduler.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskCreateRequest;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskDeleteRequest;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskPublishRequest;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskResponse;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskUpdateRequest;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;
import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskStatus;
import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskType;
import com.laosuye.verflow.modules.scheduler.mapper.ScheduledTaskMapper;
import com.laosuye.verflow.modules.system.service.SysUserService;
import jakarta.annotation.Resource;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 定时任务业务服务。负责 Cron 校验与下次触发时间计算、创建校验、CRUD、到期领取与执行结果回写。
 * 所有状态更新都带原状态条件,避免并发覆盖;业务触发动作由各模块处理器完成。
 * V3 起周期任务成功后不进入终态,而是重算 next_fire_time 恢复待排队。
 *
 * @author laosuye
 */
@Service
public class ScheduledTaskService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ScheduledTaskService.class);

    /** 任务编号日期前缀格式。 */
    private static final DateTimeFormatter TASK_DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;
    /** 任务编号生成的最大重试次数,覆盖并发插入导致的编号冲突。 */
    private static final int TASK_NO_RETRY_COUNT = 3;
    /** 失败原因入库前截断长度,与数据库字段保持一致。 */
    private static final int MAX_ERROR_LENGTH = 1000;
    /** 发布配置范围类型,快捷创建与处理器共用。 */
    public static final String SCOPE_TYPE_DEPLOYMENT_CONFIG = "DEPLOYMENT_CONFIG";

    /** 定时任务数据访问对象。 */
    @Resource
    private ScheduledTaskMapper scheduledTaskMapper;
    /** JSON 序列化器,用于写入与读取执行结果摘要。 */
    @Resource
    private ObjectMapper objectMapper;
    /** 系统用户服务,用于把创建人主键解析为显示名称。 */
    @Autowired
    private SysUserService sysUserService;
    /** 业务模块注册的处理器列表,用于校验任务类型与执行创建前的业务校验。 */
    @Autowired
    private List<ScheduledTaskHandler> handlers;

    /**
     * 创建定时任务。校验 Cron 并计算首触发时间,再确认任务类型已注册并完成业务侧前置校验,最后落库。
     *
     * @param request 创建请求
     * @return 保存后的任务响应
     */
    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskResponse create(ScheduledTaskCreateRequest request) {
        LocalDateTime nextFireTime = requireNextFireTime(request.cronExpression(), LocalDateTime.now());

        ScheduledTask task = new ScheduledTask();
        task.setTaskType(request.taskType());
        task.setTitle(request.title() == null || request.title().isBlank()
                ? ScheduledTaskType.labelOf(request.taskType()) : request.title());
        task.setRemark(request.remark());
        task.setScopeType(request.scopeType());
        task.setScopeId(request.scopeId());
        task.setPayloadJson(request.payloadJson());
        task.setCronExpression(request.cronExpression());
        task.setNextFireTime(nextFireTime);
        task.setStatus(ScheduledTaskStatus.WAITING.getValue());
        task.setEnabled(request.enabled() == null || request.enabled());
        task.setRetryCount(0);
        task.setMaxRetry(3);
        task.setIdempotentKey(request.requestId());
        // 先确认任务类型已注册并做业务侧前置校验,避免创建出到期必定失败的任务
        ScheduledTaskHandler handler = resolveHandler(task.getTaskType());
        if (handler == null) {
            throw new IllegalArgumentException("不支持的任务类型：" + task.getTaskType());
        }
        handler.validateForCreate(task);
        ScheduledTask saved = insertWithRetry(task);
        LOGGER.info("创建定时任务 scheduledTaskId={} taskNo={} taskType={} cron={} nextFireTime={}",
                saved.getId(), saved.getTaskNo(), saved.getTaskType(), saved.getCronExpression(),
                saved.getNextFireTime());
        return toResponse(saved);
    }

    /**
     * 快捷创建定时发布任务。任务保存发布配置、打包配置、分支与 Cron,不再绑定任何既有发布申请。
     *
     * @param request 快捷创建请求
     * @return 创建后的任务响应
     */
    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskResponse createReleasePublish(ScheduledTaskPublishRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("deploymentConfigId", request.deploymentConfigId());
        payload.put("buildConfigId", request.buildConfigId());
        payload.put("branchName", request.branchName());
        payload.put("hostIds", request.hostIds() == null ? List.of() : request.hostIds());
        payload.put("content", request.content());
        payload.put("description", request.description());
        ScheduledTaskCreateRequest createRequest = new ScheduledTaskCreateRequest(request.requestId(),
                ScheduledTaskType.RELEASE_PUBLISH.getCode(), request.cronExpression(),
                SCOPE_TYPE_DEPLOYMENT_CONFIG, request.deploymentConfigId(), request.title(),
                toJson(payload), request.remark(), request.enabled());
        return create(createRequest);
    }

    /**
     * 快捷创建定时删除任务。任务保存清理范围与保留份数,到期按规则保留最近 N 份。
     *
     * @param request 快捷创建请求
     * @return 创建后的任务响应
     */
    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskResponse createReleaseDelete(ScheduledTaskDeleteRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("deploymentConfigId", request.deploymentConfigId());
        payload.put("keepCount", request.keepCount());
        ScheduledTaskCreateRequest createRequest = new ScheduledTaskCreateRequest(request.requestId(),
                ScheduledTaskType.RELEASE_DELETE.getCode(), request.cronExpression(),
                SCOPE_TYPE_DEPLOYMENT_CONFIG, request.deploymentConfigId(), request.title(),
                toJson(payload), request.remark(), request.enabled());
        return create(createRequest);
    }

    /** 把 payload 快照序列化为 JSON,序列化失败时抛出可读异常由全局处理器返回。 */
    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("任务参数序列化失败：" + exception.getMessage());
        }
    }

    /**
     * 插入任务:幂等键已存在时直接返回既有任务,编号冲突时重新生成编号。
     * 幂等命中不视为失败,保证前端超时或重复点击不会产生两条同请求任务。
     */
    private ScheduledTask insertWithRetry(ScheduledTask task) {
        ScheduledTask existing = findByIdempotentKey(task.getIdempotentKey());
        if (existing != null) {
            LOGGER.info("定时任务幂等命中,返回既有任务 idempotentKey={} scheduledTaskId={}",
                    task.getIdempotentKey(), existing.getId());
            return existing;
        }
        for (int attempt = 0; attempt < TASK_NO_RETRY_COUNT; attempt++) {
            task.setTaskNo(nextTaskNo());
            try {
                scheduledTaskMapper.insert(task);
                return task;
            } catch (DuplicateKeyException exception) {
                // 并发插入同一幂等键时,再查一次直接返回对方已写入的任务
                ScheduledTask concurrent = findByIdempotentKey(task.getIdempotentKey());
                if (concurrent != null) {
                    LOGGER.info("定时任务并发幂等命中 scheduledTaskId={}", concurrent.getId());
                    return concurrent;
                }
                LOGGER.warn("定时任务编号冲突,重新生成编号 taskType={} attempt={}", task.getTaskType(),
                        attempt + 1);
            }
        }
        throw new IllegalStateException("定时任务创建失败,请稍后重试");
    }

    /** 按幂等键查询已存在的任务。 */
    private ScheduledTask findByIdempotentKey(String idempotentKey) {
        if (idempotentKey == null || idempotentKey.isBlank()) return null;
        return scheduledTaskMapper.selectOne(Wrappers.<ScheduledTask>lambdaQuery()
                .eq(ScheduledTask::getIdempotentKey, idempotentKey));
    }

    /** 按任务类型编码解析已注册的处理器。 */
    private ScheduledTaskHandler resolveHandler(String taskType) {
        if (taskType == null) return null;
        return handlers.stream().filter(item -> item.supports(taskType)).findFirst().orElse(null);
    }

    /** 生成当天递增的任务编号。 */
    private String nextTaskNo() {
        String prefix = "ST" + LocalDate.now().format(TASK_DATE_FORMAT);
        Long used = scheduledTaskMapper.selectCount(Wrappers.<ScheduledTask>lambdaQuery()
                .likeRight(ScheduledTask::getTaskNo, prefix));
        return prefix + String.format(Locale.ROOT, "%04d", (used == null ? 0 : used) + 1);
    }

    /** 校验 Cron 并计算严格晚于基准时间的下一次触发时间,不合法时抛出可读异常。 */
    private LocalDateTime requireNextFireTime(String cronExpression, LocalDateTime base) {
        if (cronExpression == null || cronExpression.isBlank()) {
            throw new IllegalArgumentException("Cron 时间表达式不能为空");
        }
        try {
            CronExpression cron = CronExpression.parse(cronExpression);
            LocalDateTime next = cron.next(base);
            if (next == null) {
                throw new IllegalArgumentException("Cron 表达式没有可用的未来触发点");
            }
            return next;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Cron 时间表达式不合法：" + exception.getMessage());
        }
    }

    /** 计算下一次触发时间,用于周期任务收敛;历史无 Cron 的任务返回 null。 */
    public LocalDateTime computeNextFireTime(String cronExpression, LocalDateTime base) {
        if (cronExpression == null || cronExpression.isBlank()) return null;
        try {
            return CronExpression.parse(cronExpression).next(base == null ? LocalDateTime.now() : base);
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("定时任务 Cron 解析失败 cron={} message={}", cronExpression, exception.getMessage());
            return null;
        }
    }

    /**
     * 修改待执行任务的 Cron、标题与备注。已派发或重试等待中的任务不可修改,修改后重算下次触发时间。
     *
     * @param id 任务主键
     * @param request 修改请求
     * @return 修改后的任务响应
     */
    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskResponse update(Long id, ScheduledTaskUpdateRequest request) {
        ScheduledTask task = getRequired(id);
        if (!ScheduledTaskStatus.WAITING.getValue().equals(task.getStatus()) || task.getNextRetryTime() != null) {
            throw new IllegalStateException("仅首次待执行的定时任务可以修改,当前状态："
                    + ScheduledTaskStatus.labelOf(task.getStatus()));
        }
        LocalDateTime nextFireTime = requireNextFireTime(request.cronExpression(), LocalDateTime.now());
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setCronExpression(request.cronExpression());
        update.setNextFireTime(nextFireTime);
        update.setTitle(request.title());
        update.setRemark(request.remark());
        if (request.enabled() != null) {
            update.setEnabled(request.enabled());
        }
        scheduledTaskMapper.updateById(update);
        LOGGER.info("修改定时任务 scheduledTaskId={} cron={} nextFireTime={}", id, request.cronExpression(),
                nextFireTime);
        return toResponse(getRequired(id));
    }

    /**
     * 切换启用状态。停用后不参与到期扫描,启用后按原 Cron 继续,不改变调度状态。
     *
     * @param id 任务主键
     * @param enabled 是否启用
     * @return 切换后的任务响应
     */
    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskResponse setEnabled(Long id, Boolean enabled) {
        if (enabled == null) {
            throw new IllegalArgumentException("启用状态不能为空");
        }
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setEnabled(enabled);
        scheduledTaskMapper.updateById(update);
        LOGGER.info("切换定时任务启用状态 scheduledTaskId={} enabled={}", id, enabled);
        return toResponse(getRequired(id));
    }

    /**
     * 取消待执行任务,取消后不再触发;已触发的业务动作不撤销。
     *
     * @param id 任务主键
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long id) {
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setStatus(ScheduledTaskStatus.CANCELLED.getValue());
        update.setFinishTime(LocalDateTime.now());
        int changed = scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                .eq(ScheduledTask::getId, id)
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.WAITING.getValue()));
        if (changed == 0) {
            throw new IllegalStateException("任务状态已变更,请刷新后重试");
        }
        LOGGER.info("取消定时任务 scheduledTaskId={}", id);
    }

    /**
     * 手动重试失败任务,重置重试计数并立即进入待执行。
     *
     * @param id 任务主键
     * @return 重试后的任务响应
     */
    @Transactional(rollbackFor = Exception.class)
    public ScheduledTaskResponse retry(Long id) {
        ScheduledTask task = getRequired(id);
        if (!ScheduledTaskStatus.FAILED.getValue().equals(task.getStatus())) {
            throw new IllegalStateException("仅失败状态的定时任务可以手动重试");
        }
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setStatus(ScheduledTaskStatus.WAITING.getValue());
        update.setRetryCount(0);
        update.setNextRetryTime(LocalDateTime.now());
        update.setFinishTime(null);
        update.setLastError(null);
        scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                .eq(ScheduledTask::getId, id)
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.FAILED.getValue()));
        LOGGER.info("手动重试定时任务 scheduledTaskId={}", id);
        return toResponse(getRequired(id));
    }

    /**
     * 删除定时任务记录本身,仅终态可删。业务记录的删除由任务到期触发,不在本方法处理。
     *
     * @param id 任务主键
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteTask(Long id) {
        ScheduledTask task = getRequired(id);
        if (!isTerminal(task.getStatus())) {
            throw new IllegalStateException("仅终态定时任务可以删除,请先取消或等待执行结束");
        }
        scheduledTaskMapper.deleteById(id);
        LOGGER.info("删除定时任务记录 scheduledTaskId={}", id);
    }

    /** 判断调度状态是否为终态。 */
    private boolean isTerminal(String status) {
        return ScheduledTaskStatus.SUCCESS.getValue().equals(status)
                || ScheduledTaskStatus.FAILED.getValue().equals(status)
                || ScheduledTaskStatus.CANCELLED.getValue().equals(status)
                || ScheduledTaskStatus.TIMEOUT.getValue().equals(status);
    }

    /**
     * 分页查询定时任务。
     *
     * @param taskNo 任务编号,可为空;消息中心跳转时用于精确定位
     * @param taskType 任务类型,可为空
     * @param status 调度状态,可为空
     * @param scopeId 任务范围主键,可为空
     * @param creatorUserId 创建人主键,可为空
     * @param pageNo 页码
     * @param pageSize 每页数量
     * @return 分页响应
     */
    public PageResponse<ScheduledTaskResponse> page(String taskNo, String taskType, String status, Long scopeId,
            Long creatorUserId, long pageNo, long pageSize) {
        LambdaQueryWrapper<ScheduledTask> query = Wrappers.<ScheduledTask>lambdaQuery()
                .eq(taskNo != null && !taskNo.isBlank(), ScheduledTask::getTaskNo, taskNo)
                .eq(taskType != null && !taskType.isBlank(), ScheduledTask::getTaskType, taskType)
                .eq(status != null && !status.isBlank(), ScheduledTask::getStatus, status)
                .eq(scopeId != null, ScheduledTask::getScopeId, scopeId)
                .eq(creatorUserId != null, ScheduledTask::getCreateUserId, creatorUserId)
                .orderByDesc(ScheduledTask::getCreateTime);
        Page<ScheduledTask> page = scheduledTaskMapper.selectPage(new Page<>(pageNo, pageSize), query);
        List<ScheduledTaskResponse> records = page.getRecords().stream().map(this::toResponse).toList();
        return new PageResponse<>(records, page.getTotal(), page.getCurrent(), page.getSize());
    }

    /**
     * 查询任务详情。
     *
     * @param id 任务主键
     * @return 任务响应
     */
    /**
     * 按主键或任务编号查询详情。路径参数既能传数据库主键（如 1），也能传业务编号（如 ST202612120001），
     * 方便从日志、消息等场景直接定位任务。两者都查不到时抛出可读异常。
     */
    public ScheduledTaskResponse getByIdOrTaskNo(String identifier) {
        ScheduledTask task = null;
        if (identifier != null && identifier.matches("\\d+")) {
            task = scheduledTaskMapper.selectById(Long.valueOf(identifier));
        }
        if (task == null && identifier != null && !identifier.isBlank()) {
            task = scheduledTaskMapper.selectOne(
                    Wrappers.<ScheduledTask>lambdaQuery().eq(ScheduledTask::getTaskNo, identifier.trim()));
        }
        if (task == null) throw new IllegalArgumentException("定时任务不存在或已删除");
        return toResponse(task);
    }

    /** 按主键读取任务,不存在时抛出可读异常。 */
    public ScheduledTaskResponse get(Long id) {
        return toResponse(getRequired(id));
    }

    /** 按主键读取任务,不存在时抛出可读异常。 */
    private ScheduledTask getRequired(Long id) {
        ScheduledTask task = scheduledTaskMapper.selectById(id);
        if (task == null) throw new IllegalArgumentException("定时任务不存在或已删除");
        return task;
    }

    /**
     * 手动领取指定任务用于立即执行一次。与到期领取共用 CAS 语义，但不检查启用状态与触发时间——
     * 手动执行是显式意图，停用或尚未到点的任务同样可以跑一次。领取时写入触发时间，
     * 返回 null 表示任务被其他线程领走或当前不处于待排队状态。
     */
    public ScheduledTask claimForManualRun(Long id) {
        LocalDateTime now = LocalDateTime.now();
        ScheduledTask task = scheduledTaskMapper.selectById(id);
        if (task == null || !ScheduledTaskStatus.WAITING.getValue().equals(task.getStatus())) {
            return null;
        }
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setStatus(ScheduledTaskStatus.RUNNING.getValue());
        update.setLastExecuteTime(now);
        update.setLastFireTime(now);
        update.setNextRetryTime(null);
        int changed = scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                .eq(ScheduledTask::getId, id)
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.WAITING.getValue()));
        if (changed == 0) return null;
        task.setStatus(ScheduledTaskStatus.RUNNING.getValue());
        task.setLastExecuteTime(now);
        task.setLastFireTime(now);
        task.setNextRetryTime(null);
        return task;
    }

    /**
     * 扫描并领取到期任务。按 next_fire_time / next_retry_time 判断到期,先查询候选再逐条 CAS 更新,
     * 更新行数为 0 表示被其他线程领走。领取时清掉旧的 next_retry_time 并写入实际触发时间。
     *
     * @param limit 单批最多领取条数
     * @return 本线程成功领取的任务列表
     */
    public List<ScheduledTask> claimDueTasks(int limit) {
        LocalDateTime now = LocalDateTime.now();
        List<ScheduledTask> candidates = scheduledTaskMapper.selectList(Wrappers.<ScheduledTask>lambdaQuery()
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.WAITING.getValue())
                .eq(ScheduledTask::getEnabled, true)
                .and(wrapper -> wrapper.le(ScheduledTask::getNextFireTime, now)
                        .or().le(ScheduledTask::getNextRetryTime, now))
                .orderByAsc(ScheduledTask::getNextFireTime)
                .last("LIMIT " + limit));
        List<ScheduledTask> claimed = new ArrayList<>();
        for (ScheduledTask task : candidates) {
            ScheduledTask update = new ScheduledTask();
            update.setId(task.getId());
            update.setStatus(ScheduledTaskStatus.RUNNING.getValue());
            update.setLastExecuteTime(now);
            update.setLastFireTime(now);
            update.setNextRetryTime(null);
            int changed = scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                    .eq(ScheduledTask::getId, task.getId())
                    .eq(ScheduledTask::getStatus, ScheduledTaskStatus.WAITING.getValue()));
            if (changed > 0) {
                task.setStatus(ScheduledTaskStatus.RUNNING.getValue());
                task.setLastExecuteTime(now);
                task.setLastFireTime(now);
                task.setNextRetryTime(null);
                claimed.add(task);
            }
        }
        return claimed;
    }

    /**
     * 回写执行成功结果。周期任务重算下次触发时间并恢复待排队,不进入终态;
     * 历史单次任务无 Cron 时仍按终态收敛,保持数据兼容。
     *
     * @param id 任务主键
     * @param executionNo 业务执行编号
     */
    public void markSuccess(Long id, String executionNo) {
        markSuccess(id, executionNo, null);
    }

    /** 回写执行成功结果并保存结构化摘要。 */
    public void markSuccess(Long id, String executionNo, String resultJson) {
        ScheduledTask task = scheduledTaskMapper.selectById(id);
        if (task == null) return;
        LocalDateTime nextFireTime = computeNextFireTime(task.getCronExpression(), LocalDateTime.now());
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setExecutionNo(executionNo);
        update.setResultJson(resultJson);
        update.setLastError(null);
        update.setRetryCount(0);
        if (nextFireTime == null) {
            update.setStatus(ScheduledTaskStatus.SUCCESS.getValue());
            update.setFinishTime(LocalDateTime.now());
        } else {
            update.setStatus(ScheduledTaskStatus.WAITING.getValue());
            update.setNextFireTime(nextFireTime);
            update.setNextRetryTime(null);
            update.setFinishTime(null);
        }
        scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                .eq(ScheduledTask::getId, id)
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.RUNNING.getValue()));
    }

    /**
     * 回写跳过结果。周期任务不消耗重试、按 Cron 继续下一周期;历史单次任务无 Cron 时收敛为已取消。
     *
     * @param id 任务主键
     * @param result 处理结果
     * @param resultJson 结果摘要 JSON
     */
    public void markSkipped(Long id, ScheduledTaskResult result, String resultJson) {
        ScheduledTask task = scheduledTaskMapper.selectById(id);
        if (task == null) return;
        LocalDateTime nextFireTime = computeNextFireTime(task.getCronExpression(), LocalDateTime.now());
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setResultJson(resultJson);
        update.setLastError(truncate(result.failureReason()));
        update.setRetryCount(0);
        if (nextFireTime == null) {
            update.setStatus(ScheduledTaskStatus.CANCELLED.getValue());
            update.setFinishTime(LocalDateTime.now());
        } else {
            update.setStatus(ScheduledTaskStatus.WAITING.getValue());
            update.setNextFireTime(nextFireTime);
            update.setNextRetryTime(null);
            update.setFinishTime(null);
        }
        scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                .eq(ScheduledTask::getId, id)
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.RUNNING.getValue()));
    }

    /**
     * 回写不可重试的失败结果,任务进入失败终态。
     *
     * @param id 任务主键
     * @param result 处理结果
     * @param resultJson 结果摘要 JSON
     */
    public void markTerminal(Long id, ScheduledTaskResult result, String resultJson) {
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setStatus(result.status().getValue());
        update.setFinishTime(LocalDateTime.now());
        update.setLastError(truncate(result.failureReason()));
        update.setResultJson(resultJson);
        scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                .eq(ScheduledTask::getId, id)
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.RUNNING.getValue()));
    }

    /**
     * 可重试失败的回写结果，供派发器决定推送哪类消息。
     *
     * @param retryCount 本次累计重试次数
     * @param terminal 是否已达到上限转入失败终态
     */
    public record RetryOutcome(int retryCount, boolean terminal) {
    }

    /**
     * 回写可重试结果。达到上限转失败终态,否则按退避策略安排下次执行。
     *
     * @param id 任务主键
     * @param result 处理结果
     * @param resultJson 结果摘要 JSON
     * @return 本次重试次数与是否转入失败终态
     */
    public RetryOutcome markRetry(Long id, ScheduledTaskResult result, String resultJson) {
        ScheduledTask task = scheduledTaskMapper.selectById(id);
        if (task == null) return new RetryOutcome(0, false);
        int retryCount = (task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1;
        int maxRetry = task.getMaxRetry() == null ? 3 : task.getMaxRetry();
        ScheduledTask update = new ScheduledTask();
        update.setId(id);
        update.setRetryCount(retryCount);
        update.setLastError(truncate(result.failureReason()));
        update.setResultJson(resultJson);
        boolean terminal = retryCount >= maxRetry;
        if (terminal) {
            update.setStatus(ScheduledTaskStatus.FAILED.getValue());
            update.setFinishTime(LocalDateTime.now());
        } else {
            update.setStatus(ScheduledTaskStatus.WAITING.getValue());
            update.setNextRetryTime(LocalDateTime.now().plusMinutes(backoffMinutes(retryCount)));
        }
        scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                .eq(ScheduledTask::getId, id)
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.RUNNING.getValue()));
        return new RetryOutcome(retryCount, terminal);
    }

    /** 重试退避:1、5、15、30 分钟。 */
    private int backoffMinutes(int retryCount) {
        return switch (retryCount) {
            case 1 -> 1;
            case 2 -> 5;
            case 3 -> 15;
            default -> 30;
        };
    }

    /**
     * 服务启动时收敛残留的执行中任务。派发动作本身很短,超过租约仍未回写说明进程中断。
     *
     * @param lease 执行租约,超过该时长视为中断
     * @return 重新排队的任务数量
     */
    public int recoverStaleRunning(Duration lease) {
        LocalDateTime threshold = LocalDateTime.now().minus(lease);
        List<ScheduledTask> stale = scheduledTaskMapper.selectList(Wrappers.<ScheduledTask>lambdaQuery()
                .eq(ScheduledTask::getStatus, ScheduledTaskStatus.RUNNING.getValue())
                .le(ScheduledTask::getLastExecuteTime, threshold));
        for (ScheduledTask task : stale) {
            ScheduledTask update = new ScheduledTask();
            update.setId(task.getId());
            update.setStatus(ScheduledTaskStatus.WAITING.getValue());
            update.setNextRetryTime(LocalDateTime.now());
            update.setRetryCount((task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1);
            update.setLastError("服务重启导致调度中断,任务已重新排队");
            scheduledTaskMapper.update(update, Wrappers.<ScheduledTask>lambdaUpdate()
                    .eq(ScheduledTask::getId, task.getId())
                    .eq(ScheduledTask::getStatus, ScheduledTaskStatus.RUNNING.getValue()));
        }
        if (!stale.isEmpty()) {
            LOGGER.warn("重启收敛残留定时任务 count={}", stale.size());
        }
        return stale.size();
    }

    /** 截断失败原因,避免超出数据库字段长度。 */
    private String truncate(String reason) {
        if (reason == null) return null;
        return reason.length() <= MAX_ERROR_LENGTH ? reason : reason.substring(0, MAX_ERROR_LENGTH);
    }

    /** 把处理结果序列化为 JSON 摘要,失败时返回空对象字符串,不影响状态回写。 */
    public String writeResultJson(ScheduledTaskResult result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException exception) {
            LOGGER.warn("定时任务结果序列化失败 reason={}", exception.getMessage());
            return "{}";
        }
    }

    /** 把实体转换为响应,类型与状态展示名在服务端解析,前端不自行推导。 */
    private ScheduledTaskResponse toResponse(ScheduledTask task) {
        ScheduledTaskHandler handler = resolveHandler(task.getTaskType());
        String bizStatusLabel = null;
        if (handler != null) {
            try {
                bizStatusLabel = handler.describeBizStatus(task);
            } catch (RuntimeException exception) {
                // 业务状态只是附加展示,查询失败不影响任务信息本身
                LOGGER.warn("查询定时任务业务状态失败 scheduledTaskId={} message={}", task.getId(),
                        exception.getMessage());
            }
        }
        return new ScheduledTaskResponse(task.getId(), task.getTaskNo(), task.getTaskType(),
                ScheduledTaskType.labelOf(task.getTaskType()), task.getTitle(), task.getBizType(), task.getBizId(),
                task.getScheduledTime(), task.getCronExpression(), task.getNextFireTime(), task.getLastFireTime(),
                task.getScopeType(), task.getScopeId(), task.getStatus(), ScheduledTaskStatus.labelOf(task.getStatus()),
                bizStatusLabel, task.getRetryCount(), task.getMaxRetry(), task.getNextRetryTime(),
                task.getLastExecuteTime(), task.getFinishTime(), task.getExecutionNo(), task.getResultJson(),
                task.getLastError(), sysUserService.resolveName(task.getCreateUserId()), task.getCreateTime(),
                task.getRemark(), task.getEnabled());
    }
}
