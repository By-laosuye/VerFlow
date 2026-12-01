package com.laosuye.verflow.modules.database.dto;

import java.util.List;

/**
 * 一键批量执行结果，汇总成功与失败条目供前端展示。
 *
 * @param total 本次扫描到的未同步脚本数
 * @param successCount 执行成功数
 * @param failedCount 执行失败数
 * @param items 逐条执行明细，按日期升序
 * @author laosuye
 */
public record DbScriptBatchResult(int total, int successCount, int failedCount, List<Item> items) {

    /** 单条脚本的执行结果明细。 */
    public record Item(Long scriptId, java.time.LocalDate scriptDate, String provider,
            String description, String databaseConfigName, boolean success, String executionNo,
            String message) {
    }
}
