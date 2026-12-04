package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.modules.release.dto.GitCommitInfoResponse;

/**
 * 分支上下文：一次仓库拉取同时得到的最新提交与提交范围。
 * 在线打包页面既要用最新提交确认发布内容，又要用提交范围生成发布说明，
 * 两者来自同一次拉取，避免为了两份数据各拉一遍仓库历史。
 *
 * @param commit 分支最新提交
 * @param range 上次成功发布到当前分支的提交范围
 * @author laosuye
 */
public record BranchInspectResult(GitCommitInfoResponse commit, GitCommitRange range) {
}
