package com.laosuye.verflow.modules.database.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 发布触发的数据库脚本执行汇总，随发布进度一起返回，用于进度页展示脚本步骤结果。
 *
 * @param total 本次应执行的脚本数
 * @param successCount 执行成功数
 * @param failedCount 执行失败数
 * @param items 逐条脚本执行结果
 * @author laosuye
 */
public record DbScriptReleaseResult(int total, int successCount, int failedCount, List<Item> items) {

    /** 单条脚本执行结果摘要。 */
    public record Item(Long executionId, Long scriptId, LocalDate scriptDate, String status,
            String resultMessage) {
    }

    /** 空结果，未关联数据库或没有待执行脚本时使用。 */
    public static DbScriptReleaseResult empty() {
        return new DbScriptReleaseResult(0, 0, 0, List.of());
    }
}
