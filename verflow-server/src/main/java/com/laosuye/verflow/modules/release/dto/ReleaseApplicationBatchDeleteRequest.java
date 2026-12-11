package com.laosuye.verflow.modules.release.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 批量删除发布记录请求。
 * 一次最多 50 条,与列表页每页上限 100 保持一致的可操作范围,避免一次请求占用过长清理时间。
 *
 * @param ids 待删除的发布记录主键列表
 * @author laosuye
 */
public record ReleaseApplicationBatchDeleteRequest(
        @NotEmpty(message = "请至少选择一条发布记录")
        @Size(max = 50, message = "一次最多删除50条发布记录")
        List<@NotNull(message = "发布记录主键不能为空") Long> ids) {
}
