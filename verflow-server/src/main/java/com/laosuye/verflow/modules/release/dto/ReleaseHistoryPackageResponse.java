package com.laosuye.verflow.modules.release.dto;

import java.time.LocalDateTime;

/**
 * 可复用历史发布包选项,来源为同一应用与环境下历史发布申请使用过的发布包。
 *
 * @param releaseApplicationId 历史发布申请主键
 * @param versionNo 历史发布版本号
 * @param packageName 发布包文件名
 * @param packageSize 发布包字节大小
 * @param packageSha256 发布包 SHA-256 校验值
 * @param packageSourceType 历史发布包原始来源编码
 * @param packageSourceLabel 历史发布包原始来源名称
 * @param releaseTime 历史发布时间
 * @author laosuye
 */
public record ReleaseHistoryPackageResponse(Long releaseApplicationId, String versionNo, String packageName,
        Long packageSize, String packageSha256, String packageSourceType, String packageSourceLabel,
        LocalDateTime releaseTime) {
}