package com.laosuye.verflow.modules.release.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 新增发布申请请求,发布配置与发布包来源必须由前端显式选择,服务端仍会重新校验。
 *
 * @param deploymentConfigId 发布配置主键
 * @param hostIds 本次发布实际选定的主机主键集合,只能缩小发布配置已关联的主机范围
 * @param packageSourceType 发布包来源编码
 * @param artifactId 打包产物主键,仅打包产物来源必填
 * @param historyReleaseApplicationId 历史发布申请主键,仅历史包来源必填
 * @param uploadToken 上传令牌,仅上传新包来源必填
 * @param buildConfigId 构建配置主键,仅在线打包来源必填
 * @param branchName 在线打包分支名称,仅在线打包来源必填
 * @param commitId 分支最新提交完整标识,仅在线打包来源保存快照
 * @param commitMessage 分支最新提交说明,仅在线打包来源保存快照
 * @param commitAuthor 分支最新提交作者,仅在线打包来源保存快照
 * @param commitTime 分支最新提交时间,原样回传服务端返回的原始文本
 * @param content 发布内容
 * @param description 发布说明
 * @param rollbackDescription 回滚说明
 * @author laosuye
 */
public record ReleaseApplicationCreateRequest(
        @NotNull(message = "请选择发布配置")
        Long deploymentConfigId,
        @NotEmpty(message = "请至少选择一台发布主机")
        @Size(max = 20, message = "单次发布的选中主机不能超过20台")
        List<Long> hostIds,
        @NotBlank(message = "请选择发布包来源")
        @Pattern(regexp = "^(UPLOAD|BUILD_ARTIFACT|HISTORY|ONLINE_BUILD)$", message = "发布包来源类型不合法")
        String packageSourceType,
        Long artifactId,
        Long historyReleaseApplicationId,
        @Size(max = 64, message = "上传令牌格式不合法")
        String uploadToken,
        Long buildConfigId,
        @Size(max = 255, message = "分支名称不能超过255个字符")
        String branchName,
        @Size(max = 64, message = "提交标识不能超过64个字符")
        String commitId,
        @Size(max = 500, message = "提交说明不能超过500个字符")
        String commitMessage,
        @Size(max = 128, message = "提交作者不能超过128个字符")
        String commitAuthor,
        @Size(max = 64, message = "提交时间格式不合法")
        String commitTime,
        @Size(max = 1000, message = "发布内容不能超过1000个字符")
        String content,
        @Size(max = 1000, message = "发布说明不能超过1000个字符")
        String description,
        @Size(max = 1000, message = "回滚说明不能超过1000个字符")
        String rollbackDescription) {
}