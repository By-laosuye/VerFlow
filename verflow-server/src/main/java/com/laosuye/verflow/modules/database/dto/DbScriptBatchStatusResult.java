package com.laosuye.verflow.modules.database.dto;

/**
 * 批量状态流转结果，跳过不合法状态的脚本不计入成功数。
 *
 * @param total 本次提交的脚本数
 * @param successCount 状态变更成功数
 * @param skippedCount 因状态不合法而跳过的数量
 * @author laosuye
 */
public record DbScriptBatchStatusResult(int total, int successCount, int skippedCount) {
}
