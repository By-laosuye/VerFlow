package com.laosuye.verflow.modules.database.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 批量标记脚本已同步请求。
 *
 * @param ids 待标记脚本主键列表
 * @author laosuye
 */
public record DbScriptBatchMarkRequest(
        @NotEmpty(message = "请至少选择一条脚本")
        List<Long> ids) {
}
