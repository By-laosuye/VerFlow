package com.laosuye.verflow.modules.release.dto;

import java.util.List;

/**
 * 批量删除发布记录结果。
 * 逐条返回成功与失败原因:单条失败不影响其余记录,由页面提示用户对失败项重试。
 *
 * @param total 本次提交的去重后记录数
 * @param successCount 删除成功数(含已被他人删除的记录)
 * @param failedCount 删除失败数
 * @param items 逐条结果明细,顺序与请求一致
 * @author laosuye
 */
public record ReleaseApplicationBatchDeleteResult(int total, int successCount, int failedCount, List<Item> items) {

    /**
     * 单条发布记录的删除结果。
     *
     * @param id 发布记录主键
     * @param versionNo 版本号快照,记录已被删除时为空
     * @param success 是否删除成功
     * @param message 成功或失败的说明文案
     */
    public record Item(Long id, String versionNo, boolean success, String message) {
    }
}
