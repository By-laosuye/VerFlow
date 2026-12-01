package com.laosuye.verflow.modules.delivery.dto;

import java.util.List;

/**
 * 远程 Git 分支查询结果。
 *
 * @param branches 远程分支名称集合
 * @author laosuye
 */
public record GitBranchQueryResponse(List<String> branches) {
}
