package com.laosuye.verflow.modules.release.service.scheduler;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigResponse;
import com.laosuye.verflow.modules.deployment.service.DeploymentConfigService;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationCreateRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseExecutionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseHostSnapshotResponse;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.enums.PackageSourceType;
import com.laosuye.verflow.modules.release.enums.ReleaseStatus;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationMapper;
import com.laosuye.verflow.modules.release.service.ReleaseApplicationService;
import com.laosuye.verflow.modules.release.service.ReleaseExecutionService;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;
import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskType;
import com.laosuye.verflow.modules.scheduler.service.ScheduledTaskHandler;
import com.laosuye.verflow.modules.scheduler.service.ScheduledTaskResult;
import jakarta.annotation.Resource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 定时发布处理器。任务只保存发布配置、打包配置、分支与 Cron,不再绑定既有发布申请;
 * 到期时先按规则复核前置条件,再由平台内部创建一条在线打包来源的发布申请并立即发起执行。
 * 创建与执行全部复用发布模块现有服务,不重写发布引擎。
 *
 * @author laosuye
 */
@Component
public class ReleasePublishHandler implements ScheduledTaskHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleasePublishHandler.class);
    /** payload 反序列化目标类型。 */
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    /** 定时任务 JSON 序列化器。 */
    @Autowired
    private ObjectMapper objectMapper;
    /** 发布申请服务,内部创建申请与前置校验均复用。 */
    @Autowired
    private ReleaseApplicationService releaseApplicationService;
    /** 发布执行服务,触发动作完全复用现有链路。 */
    @Autowired
    private ReleaseExecutionService releaseExecutionService;
    /** 发布配置服务,用于读取应用/环境摘要与互斥预检。 */
    @Autowired
    private DeploymentConfigService deploymentConfigService;
    /** 发布申请数据访问对象,用于业务状态展示与互斥预检。 */
    @Resource
    private ReleaseApplicationMapper releaseApplicationMapper;

    /** 仅处理定时发布类型。 */
    @Override
    public boolean supports(String taskType) {
        return ScheduledTaskType.RELEASE_PUBLISH.getCode().equals(taskType);
    }

    /**
     * 创建校验:复用新建发布申请的全部规则(配置/环境启用、主机范围、打包配置、分支),
     * 但只校验不落库,避免创建出到期必定跳过的任务。
     */
    @Override
    public void validateForCreate(ScheduledTask task) {
        PublishParams params = parsePayload(task);
        releaseApplicationService.validateForSchedule(buildCreateRequest(params, resolveHostIds(params)));
    }

    /**
     * 查询该发布配置下最近一次内部发布申请的状态,供任务列表与调度状态分列展示。
     * 任务不再绑定固定申请,业务状态取该配置范围的最新记录。
     */
    @Override
    public String describeBizStatus(ScheduledTask task) {
        try {
            Long configId = parsePayload(task).deploymentConfigId();
            ReleaseApplication latest = releaseApplicationMapper.selectOne(Wrappers.<ReleaseApplication>lambdaQuery()
                    .eq(ReleaseApplication::getDeploymentConfigId, configId)
                    .orderByDesc(ReleaseApplication::getCreateTime)
                    .orderByDesc(ReleaseApplication::getId)
                    .last("LIMIT 1"));
            return latest == null ? "暂无发布记录" : ReleaseStatus.labelOf(latest.getStatus());
        } catch (RuntimeException exception) {
            // 附加展示信息查询失败时返回空,不影响任务列表
            return null;
        }
    }

    /** 生成执行日志中的执行对象摘要:应用 / 环境 / 分支。 */
    @Override
    public String describeTarget(ScheduledTask task) {
        try {
            PublishParams params = parsePayload(task);
            DeploymentConfigResponse config = deploymentConfigService.get(params.deploymentConfigId());
            return config.applicationName() + " / " + config.environmentName() + " / " + params.branchName();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /**
     * 到期触发:先做互斥预检避免产生孤儿申请,再内部创建发布申请并立即发起执行。
     * 配置停用等前置变化返回跳过;互斥占用或瞬时异常返回可重试;不向下层泄漏异常。
     */
    @Override
    public ScheduledTaskResult execute(ScheduledTask task) {
        try {
            PublishParams params = parsePayload(task);
            DeploymentConfigResponse config = deploymentConfigService.get(params.deploymentConfigId());
            if (hasRunningRelease(config)) {
                return ScheduledTaskResult.retry("目标应用在当前环境已有执行中的发布，等待下次触发");
            }
            List<Long> hostIds = resolveHostIds(params);
            ReleaseApplicationCreateRequest request = buildCreateRequest(params, hostIds);
            ReleaseApplicationResponse created = releaseApplicationService.create(request);
            ReleaseExecutionResponse execution = releaseExecutionService.execute(created.id());

            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("releaseApplicationId", created.id());
            summary.put("versionNo", created.versionNo());
            summary.put("executionNo", execution.executionNo());
            summary.put("hostCount", hostIds.size());
            LOGGER.info("定时发布触发成功 scheduledTaskId={} releaseApplicationId={} executionNo={}",
                    task.getId(), created.id(), execution.executionNo());
            return ScheduledTaskResult.success(execution.executionNo(), summary);
        } catch (IllegalArgumentException exception) {
            return ScheduledTaskResult.skipped("定时发布前置条件不满足：" + exception.getMessage());
        } catch (IllegalStateException exception) {
            return ScheduledTaskResult.retry("定时发布触发条件暂不满足：" + exception.getMessage());
        }
    }

    /** 同一应用与环境存在执行中的发布时先跳过创建,避免每次重试都留下一条待执行申请。 */
    private boolean hasRunningRelease(DeploymentConfigResponse config) {
        Long count = releaseApplicationMapper.selectCount(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getApplicationId, config.applicationId())
                .eq(ReleaseApplication::getEnvironmentId, config.environmentId())
                .eq(ReleaseApplication::getStatus, ReleaseStatus.RUNNING.getValue()));
        return count != null && count > 0;
    }

    /** 按任务参数构造在线打包来源的发布申请请求,提交信息与回滚说明留空。 */
    private ReleaseApplicationCreateRequest buildCreateRequest(PublishParams params, List<Long> hostIds) {
        return new ReleaseApplicationCreateRequest(params.deploymentConfigId(), hostIds,
                PackageSourceType.ONLINE_BUILD.getCode(), null, null, null,
                params.buildConfigId(), params.branchName(), null, null, null, null,
                params.content(), params.description(), null);
    }

    /** 目标主机:任务显式勾选时按勾选范围,为空时取发布配置已启用的全部主机。 */
    private List<Long> resolveHostIds(PublishParams params) {
        if (params.hostIds() != null && !params.hostIds().isEmpty()) {
            return params.hostIds();
        }
        List<Long> enabled = releaseApplicationService.listConfigHosts(params.deploymentConfigId()).stream()
                .map(ReleaseHostSnapshotResponse::hostId).toList();
        if (enabled.isEmpty()) {
            throw new IllegalArgumentException("发布配置没有启用的目标主机");
        }
        return enabled;
    }

    /** 解析任务参数快照,必填项缺失时抛出可读异常。 */
    private PublishParams parsePayload(ScheduledTask task) {
        if (task.getPayloadJson() == null || task.getPayloadJson().isBlank()) {
            throw new IllegalArgumentException("任务参数缺少发布配置或打包配置");
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(task.getPayloadJson(), MAP_TYPE);
            if (payload == null) throw new IllegalArgumentException("任务参数格式错误");
            Long deploymentConfigId = requireLong(payload, "deploymentConfigId", "发布配置");
            Long buildConfigId = requireLong(payload, "buildConfigId", "打包配置");
            Object branchValue = payload.get("branchName");
            if (!(branchValue instanceof String branch) || branch.isBlank()) {
                throw new IllegalArgumentException("任务参数缺少打包分支");
            }
            List<Long> hostIds = List.of();
            Object hostValue = payload.get("hostIds");
            if (hostValue instanceof List<?> list) {
                hostIds = list.stream().filter(item -> item instanceof Number)
                        .map(item -> ((Number) item).longValue()).distinct().toList();
            }
            Object content = payload.get("content");
            Object description = payload.get("description");
            return new PublishParams(deploymentConfigId, buildConfigId, branch, hostIds,
                    content instanceof String text ? text : null,
                    description instanceof String text ? text : null);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("定时任务参数格式错误：" + exception.getMessage());
        }
    }

    /** 读取必填的 Long 参数。 */
    private Long requireLong(Map<String, Object> payload, String key, String label) {
        Object value = payload.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("任务参数缺少" + label);
        }
        return number.longValue();
    }

    /** 定时发布执行参数快照。 */
    private record PublishParams(Long deploymentConfigId, Long buildConfigId, String branchName,
            List<Long> hostIds, String content, String description) {
    }
}
