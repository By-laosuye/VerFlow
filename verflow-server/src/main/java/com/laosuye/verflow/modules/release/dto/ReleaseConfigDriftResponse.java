package com.laosuye.verflow.modules.release.dto;

import java.util.List;

/**
 * 发布配置漂移响应：供发布确认弹窗在发起执行前提示「申请快照已和当前发布配置不一致」。
 * 只做提示，不阻断发布——执行链路始终按申请提交时固化的快照执行，避免配置被改动后行为漂移。
 *
 * @param releaseApplicationId 发布申请主键
 * @param configAvailable 当前发布配置是否仍存在；被删除时为 false，仅能提示配置已失效
 * @param items 差异项集合，为空表示快照与当前配置一致
 * @author laosuye
 */
public record ReleaseConfigDriftResponse(Long releaseApplicationId, boolean configAvailable,
        List<ReleaseConfigDriftItem> items) {
}
