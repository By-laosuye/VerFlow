package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.modules.release.enums.ReleaseHostStep;

/**
 * 单台主机当前步骤变化回调。
 * 主机部署服务在每个受控步骤开始(执行或跳过)时通知调用方,
 * 由发布执行服务按“完成度最慢的主机”聚合为全局步骤,
 * 只有一台主机真正完成某步骤并进入下一步骤后,全局步骤才会推进。
 *
 * @author laosuye
 */
@FunctionalInterface
public interface ReleaseHostStepListener {

    /** 不做任何处理的监听器,用于不需要聚合进度的场景。 */
    ReleaseHostStepListener NOOP = (hostId, step) -> { };

    /**
     * 主机进入某个受控步骤。
     *
     * @param hostId 目标主机主键
     * @param step 主机当前步骤
     */
    void onHostStep(Long hostId, ReleaseHostStep step);
}
