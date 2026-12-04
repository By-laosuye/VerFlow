package com.laosuye.verflow.modules.release.dto;

/**
 * 分支上下文查询结果：一次仓库拉取同时返回最新提交与提交范围概况。
 * 在线打包页面用最新提交确认发布内容，用提交条数与基点判断发布说明的覆盖范围。
 * 提交明细不返回给前端，只用于服务端生成发布说明，避免把整段提交历史暴露到浏览器。
 *
 * @param commit 分支最新提交
 * @param commitCount 上次成功发布到当前分支之间的提交条数
 * @param baseCommitId 参与比较的基点提交标识，未找到历史发布时为空
 * @param baseResolved 基点是否在本次可拉取的历史内命中
 * @param warning 范围退化提示，正常范围为空
 * @author laosuye
 */
public record BranchInspectResponse(
        GitCommitInfoResponse commit,
        int commitCount,
        String baseCommitId,
        boolean baseResolved,
        String warning) {
}
