package com.laosuye.verflow.modules.release.dto;

import java.time.LocalDateTime;

/**
 * 发布确认弹窗展示的当前线上版本信息。
 * 口径与首页看板一致：取指定应用与环境最近一次成功发布的记录。
 *
 * @param versionNo 最近一次成功发布的版本号，无成功记录时为空
 * @param taskType 任务类型：DEPLOY、ROLLBACK
 * @param releaseTime 最近一次成功发布时间
 * @author laosuye
 */
public record ReleaseCurrentVersionResponse(String versionNo, String taskType, LocalDateTime releaseTime) {

    /** 构造无成功发布记录时的空响应，供首次发布场景展示占位文案。 */
    public static ReleaseCurrentVersionResponse empty() {
        return new ReleaseCurrentVersionResponse(null, null, null);
    }
}
