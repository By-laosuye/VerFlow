package com.laosuye.verflow.modules.database.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * 数据库脚本新增或修改请求。
 * 同步状态不随表单提交：新增固定为未同步，状态流转走执行、标记已同步与重置接口。
 *
 * @param scriptDate 脚本业务日期
 * @param provider 脚本提供人
 * @param databaseConfigId 关联数据库配置主键
 * @param sqlContent SQL 内容
 * @param description 脚本说明
 * @author laosuye
 */
public record DbScriptRequest(
        @NotNull(message = "脚本日期不能为空")
        LocalDate scriptDate,
        @Size(max = 64, message = "提供人不能超过64个字符")
        String provider,
        @NotNull(message = "关联数据库不能为空")
        Long databaseConfigId,
        @NotBlank(message = "SQL 内容不能为空")
        String sqlContent,
        @Size(max = 255, message = "脚本说明不能超过255个字符")
        String description) {
}
