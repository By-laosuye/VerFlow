package com.laosuye.verflow.modules.database.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 批量重置脚本请求。
 *
 * @param ids 待重置脚本主键列表
 * @param reason 重置原因，强制留痕
 * @author laosuye
 */
public record DbScriptBatchResetRequest(
        @NotEmpty(message = "请至少选择一条脚本")
        List<Long> ids,
        @NotBlank(message = "重置原因不能为空")
        @Size(max = 255, message = "重置原因不能超过255个字符")
        String reason) {
}
