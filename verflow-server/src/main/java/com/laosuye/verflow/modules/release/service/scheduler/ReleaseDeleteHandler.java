package com.laosuye.verflow.modules.release.service.scheduler;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigResponse;
import com.laosuye.verflow.modules.deployment.service.DeploymentConfigService;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationBatchDeleteResult;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.enums.ReleaseStatus;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationMapper;
import com.laosuye.verflow.modules.release.service.ReleaseApplicationService;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;
import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskStatus;
import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskType;
import com.laosuye.verflow.modules.scheduler.mapper.ScheduledTaskMapper;
import com.laosuye.verflow.modules.scheduler.service.ScheduledTaskHandler;
import com.laosuye.verflow.modules.scheduler.service.ScheduledTaskResult;
import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 定时删除发布记录处理器。任务只保存发布配置范围与保留份数,不再绑定具体发布申请主键;
 * 到期时统计范围内记录,份数未超保留数则跳过,超出部分取最旧记录并复用现有批量删除清理链路。
 *
 * @author laosuye
 */
@Component
public class ReleaseDeleteHandler implements ScheduledTaskHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseDeleteHandler.class);
    /** payload 与历史结果 JSON 的反序列化目标类型。 */
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    /** 保留份数上限,与创建请求校验保持一致。 */
    private static final int MAX_KEEP_COUNT = 1000;
    /** 不纳入删除候选的状态:执行中与待执行。 */
    private static final List<String> PROTECTED_STATUSES = List.of(
            ReleaseStatus.RUNNING.getValue(), ReleaseStatus.WAITING.getValue());

    /** 定时任务 JSON 序列化器。 */
    @Autowired
    private ObjectMapper objectMapper;
    /** 发布申请服务,删除与清理动作完全复用现有链路。 */
    @Autowired
    private ReleaseApplicationService releaseApplicationService;
    /** 发布申请数据访问对象,用于范围统计与候选筛选。 */
    @Resource
    private ReleaseApplicationMapper releaseApplicationMapper;
    /** 发布配置服务,用于执行对象摘要与配置存在性校验。 */
    @Autowired
    private DeploymentConfigService deploymentConfigService;
    /** 定时任务数据访问对象,直接查询避免注入 Service 造成 Handler 与调度服务的循环依赖。 */
    @Resource
    private ScheduledTaskMapper scheduledTaskMapper;

    /** 仅处理定时删除发布记录类型。 */
    @Override
    public boolean supports(String taskType) {
        return ScheduledTaskType.RELEASE_DELETE.getCode().equals(taskType);
    }

    /**
     * 创建校验:发布配置存在、保留份数合法,且同一发布配置下不存在另一条启用中的定时删除任务。
     */
    @Override
    public void validateForCreate(ScheduledTask task) {
        DeleteParams params = parsePayload(task);
        deploymentConfigService.get(params.deploymentConfigId());
        if (params.keepCount() < 1 || params.keepCount() > MAX_KEEP_COUNT) {
            throw new IllegalArgumentException("保留份数必须在 1 到 " + MAX_KEEP_COUNT + " 之间");
        }
        if (hasActiveDeleteTask(params.deploymentConfigId())) {
            throw new IllegalStateException("该发布配置已有启用中的定时删除任务，请勿重复创建");
        }
    }

    /** 查询同一发布配置下是否已有待排队或执行中的定时删除任务。 */
    private boolean hasActiveDeleteTask(Long deploymentConfigId) {
        Long count = scheduledTaskMapper.selectCount(Wrappers.<ScheduledTask>lambdaQuery()
                .eq(ScheduledTask::getTaskType, ScheduledTaskType.RELEASE_DELETE.getCode())
                .eq(ScheduledTask::getScopeId, deploymentConfigId)
                .in(ScheduledTask::getStatus, ScheduledTaskStatus.WAITING.getValue(),
                        ScheduledTaskStatus.RUNNING.getValue()));
        return count != null && count > 0;
    }

    /** 查询当前发布配置范围内的记录份数,供任务列表与调度状态分列展示。 */
    @Override
    public String describeBizStatus(ScheduledTask task) {
        try {
            Long count = releaseApplicationMapper.selectCount(Wrappers.<ReleaseApplication>lambdaQuery()
                    .eq(ReleaseApplication::getDeploymentConfigId, parsePayload(task).deploymentConfigId()));
            return "当前 " + (count == null ? 0 : count) + " 份";
        } catch (RuntimeException exception) {
            // 附加展示信息查询失败时返回空,不影响任务列表
            return null;
        }
    }

    /** 生成执行日志中的执行对象摘要:发布配置名称与保留份数。 */
    @Override
    public String describeTarget(ScheduledTask task) {
        try {
            DeleteParams params = parsePayload(task);
            DeploymentConfigResponse config = deploymentConfigService.get(params.deploymentConfigId());
            return config.configName() + "，保留最近 " + params.keepCount() + " 份";
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /**
     * 到期执行:范围内份数不超过保留数时直接跳过;超出部分按创建时间从旧到新取候选,
     * 剔除执行中与待执行记录后复用批量删除服务,失败项通过 pendingIds 进入退避重试。
     */
    @Override
    public ScheduledTaskResult execute(ScheduledTask task) {
        DeleteParams params = parsePayload(task);
        Long total = releaseApplicationMapper.selectCount(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getDeploymentConfigId, params.deploymentConfigId()));
        long current = total == null ? 0L : total;
        if (current <= params.keepCount()) {
            String reason = "当前发布记录 " + current + " 份，未超过保留份数 " + params.keepCount() + "，本次不删除";
            LOGGER.info("定时删除跳过 scheduledTaskId={} current={} keepCount={}", task.getId(), current,
                    params.keepCount());
            return ScheduledTaskResult.skipped(reason, summarize(current, params.keepCount(), List.of(), List.of()));
        }

        int excess = (int) (current - params.keepCount());
        List<ReleaseApplication> candidates = releaseApplicationMapper.selectList(
                Wrappers.<ReleaseApplication>lambdaQuery()
                        .eq(ReleaseApplication::getDeploymentConfigId, params.deploymentConfigId())
                        .orderByAsc(ReleaseApplication::getCreateTime)
                        .orderByAsc(ReleaseApplication::getId)
                        .last("LIMIT " + excess));
        List<Long> deletable = candidates.stream()
                .filter(application -> !PROTECTED_STATUSES.contains(application.getStatus()))
                .map(ReleaseApplication::getId)
                .toList();
        if (deletable.isEmpty()) {
            String reason = "超出保留份数的记录正在执行或待执行，本次不删除";
            return ScheduledTaskResult.skipped(reason, summarize(current, params.keepCount(), List.of(), List.of()));
        }

        ReleaseApplicationBatchDeleteResult batch = releaseApplicationService.deleteBatch(deletable);
        List<Map<String, Object>> items = new ArrayList<>();
        for (ReleaseApplicationBatchDeleteResult.Item item : batch.items()) {
            items.add(buildItem(item.id(), item.versionNo(), item.success(), item.message()));
        }
        List<Long> pendingIds = batch.items().stream()
                .filter(item -> !item.success())
                .map(ReleaseApplicationBatchDeleteResult.Item::id)
                .toList();
        Map<String, Object> summary = summarize(current, params.keepCount(), items, pendingIds);
        if (pendingIds.isEmpty()) {
            LOGGER.info("定时删除完成 scheduledTaskId={} deleted={} remaining={}", task.getId(),
                    batch.successCount(), current - batch.successCount());
            return ScheduledTaskResult.success(summary);
        }
        LOGGER.warn("定时删除存在待重试记录 scheduledTaskId={} pending={}", task.getId(), pendingIds);
        return ScheduledTaskResult.retryPending("部分发布记录删除失败，等待下次重试", pendingIds, summary);
    }

    /** 构造单条删除结果,字段与批量删除接口保持一致便于前端复用展示。 */
    private Map<String, Object> buildItem(Long id, String versionNo, boolean success, String message) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("versionNo", versionNo);
        item.put("success", success);
        item.put("message", message);
        return item;
    }

    /** 汇总删除结果,写入 result_json 供详情页展示。 */
    private Map<String, Object> summarize(long current, int keepCount, List<Map<String, Object>> items,
            List<Long> pendingIds) {
        long successCount = items.stream().filter(item -> Boolean.TRUE.equals(item.get("success"))).count();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("current", current);
        summary.put("keepCount", keepCount);
        summary.put("deleteCount", items.size());
        summary.put("successCount", (int) successCount);
        summary.put("failedCount", items.size() - (int) successCount);
        summary.put("items", items);
        summary.put("pendingIds", pendingIds);
        return summary;
    }

    /** 解析任务参数快照,必填项缺失时抛出可读异常。 */
    private DeleteParams parsePayload(ScheduledTask task) {
        if (task.getPayloadJson() == null || task.getPayloadJson().isBlank()) {
            throw new IllegalArgumentException("任务参数缺少发布配置或保留份数");
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(task.getPayloadJson(), MAP_TYPE);
            if (payload == null) throw new IllegalArgumentException("任务参数格式错误");
            Object configValue = payload.get("deploymentConfigId");
            if (!(configValue instanceof Number configNumber)) {
                throw new IllegalArgumentException("任务参数缺少发布配置");
            }
            Object keepValue = payload.get("keepCount");
            if (!(keepValue instanceof Number keepNumber)) {
                throw new IllegalArgumentException("任务参数缺少保留份数");
            }
            return new DeleteParams(configNumber.longValue(), keepNumber.intValue());
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("定时任务参数格式错误：" + exception.getMessage());
        }
    }

    /** 定时删除执行参数快照。 */
    private record DeleteParams(Long deploymentConfigId, Integer keepCount) {
    }
}
