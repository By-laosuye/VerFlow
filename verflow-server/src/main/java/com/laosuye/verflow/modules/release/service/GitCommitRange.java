package com.laosuye.verflow.modules.release.service;

import java.util.List;
import java.util.Set;

/**
 * 一段提交范围的只读结果，用于生成发布说明草稿。
 * 只在服务端内部流转，不直接暴露给前端，避免把仓库内部文件路径输出到页面。
 *
 * @param commits 范围内的提交，按提交时间倒序
 * @param changedFiles 范围内所有提交涉及的文件路径去重集合
 * @param baseCommitId 本次比较使用的基点提交，未找到基点时为空
 * @param baseResolved 基点是否在本次拉取的历史中成功解析
 * @param warning 范围退化提示，正常范围为空
 * @author laosuye
 */
public record GitCommitRange(
        List<Commit> commits,
        Set<String> changedFiles,
        String baseCommitId,
        boolean baseResolved,
        String warning) {

    /** 范围内是否没有任何新提交。 */
    public boolean isEmpty() {
        return commits == null || commits.isEmpty();
    }

    /** 提交条数，空集合返回 0。 */
    public int commitCount() {
        return commits == null ? 0 : commits.size();
    }

    /**
     * 单条提交信息。
     *
     * @param commitId 完整提交标识
     * @param shortCommitId 短标识
     * @param message 提交说明
     * @param author 提交作者
     * @param commitTime 提交时间原始 ISO 文本
     * @param commitTimeText 提交时间展示文本
     * @param files 本次提交涉及的文件路径
     */
    public record Commit(
            String commitId,
            String shortCommitId,
            String message,
            String author,
            String commitTime,
            String commitTimeText,
            List<String> files) {
    }
}
