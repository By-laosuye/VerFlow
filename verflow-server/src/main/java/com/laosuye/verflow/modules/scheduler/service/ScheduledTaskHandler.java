package com.laosuye.verflow.modules.scheduler.service;

import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;

/**
 * 定时任务处理器契约。由各业务模块实现并注册为 Spring Bean,调度内核不认识具体业务。
 *
 * @author laosuye
 */
public interface ScheduledTaskHandler {

    /**
     * 判断本处理器是否支持指定任务类型。
     *
     * @param taskType 任务类型编码
     * @return 支持返回 true
     */
    boolean supports(String taskType);

    /**
     * 创建定时任务时的业务侧前置校验,默认不做校验。
     * 业务模块可覆写此方法,在落库前校验目标存在、状态允许等条件,避免到期才发现前置不满足。
     * 校验失败直接抛出可读异常,由通用创建接口统一返回给前端。
     *
     * @param task 待创建的定时任务,业务参数已固化在 payloadJson
     */
    default void validateForCreate(ScheduledTask task) {
    }

    /**
     * 查询任务目标当前的业务状态展示文案,默认不提供。
     * 调度状态与业务状态分离:列表分两列展示,避免"调度成功"被误读为"业务成功"。
     * 该方法只读,查询失败时返回 null,不影响任务本身展示。
     *
     * @param task 定时任务
     * @return 业务状态展示文案,无法判断时返回 null
     */
    default String describeBizStatus(ScheduledTask task) {
        return null;
    }

    /**
     * 生成执行日志中的执行对象摘要,默认不提供。
     * 例如定时发布展示应用/环境/分支,定时删除展示发布配置与保留份数。
     *
     * @param task 定时任务
     * @return 执行对象摘要,无法生成时返回 null
     */
    default String describeTarget(ScheduledTask task) {
        return null;
    }

    /**
     * 执行一次定时任务的触发动作。前置条件不满足时返回跳过结果,不抛异常;
     * 只有调度内核无法处理的异常才向上抛出,由内核统一收敛为失败。
     *
     * @param task 已领取的定时任务
     * @return 结构化执行结果
     */
    ScheduledTaskResult execute(ScheduledTask task);
}
