package com.laosuye.verflow.modules.database.dto;

/**
 * 脚本执行日志内容，正文来自执行记录中的 log_content 字段。
 *
 * @param executionNo 执行编号
 * @param content 日志全文
 * @param size 日志字节数
 * @param resultMessage 执行结果摘要，失败时用于展示原因
 * @author laosuye
 */
public record DbScriptLogResponse(
        String executionNo,
        String content,
        long size,
        String resultMessage) {
}
