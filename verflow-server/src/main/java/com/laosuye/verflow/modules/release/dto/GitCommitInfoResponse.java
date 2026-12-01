package com.laosuye.verflow.modules.release.dto;

/**
 * 分支最新提交信息,用于在线打包来源确认发布内容。
 * 只返回提交标识、说明、作者与提交时间,不包含仓库地址中的凭证。
 *
 * @param commitId 提交完整标识
 * @param shortCommitId 提交短标识,便于界面展示
 * @param message 提交说明
 * @param author 提交作者
 * @param commitTime 提交时间原始 ISO 文本,保存申请时原样回传
 * @param commitTimeText 提交时间展示文本
 * @author laosuye
 */
public record GitCommitInfoResponse(
        String commitId,
        String shortCommitId,
        String message,
        String author,
        String commitTime,
        String commitTimeText) {
}