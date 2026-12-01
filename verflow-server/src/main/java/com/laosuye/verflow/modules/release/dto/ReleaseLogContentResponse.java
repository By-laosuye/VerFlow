package com.laosuye.verflow.modules.release.dto;

/**
 * 发布执行日志全文响应。
 * 页面通过该响应一次性展示完整执行日志,并提供原始构建日志下载;
 * 日志文件较大时只返回尾部内容,truncated 标记用于提示用户下载完整文件。
 *
 * @param executionNo 执行编号
 * @param content 日志文本
 * @param size 日志文件总字节数
 * @param truncated 是否只返回了尾部内容
 * @param buildLogAvailable 是否存在归档的在线打包原始日志
 * @author laosuye
 */
public record ReleaseLogContentResponse(
        String executionNo,
        String content,
        long size,
        boolean truncated,
        boolean buildLogAvailable) {
}
