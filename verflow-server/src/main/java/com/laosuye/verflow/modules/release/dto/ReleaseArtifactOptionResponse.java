package com.laosuye.verflow.modules.release.dto;

import java.time.LocalDateTime;

/**
 * 可复用打包产物选项,仅包含构建成功且制品可用的记录。
 *
 * @param artifactId 构建产物主键
 * @param taskNo 构建任务号
 * @param artifactName 制品文件名
 * @param artifactType 制品类型
 * @param fileSize 制品字节大小
 * @param sha256 制品 SHA-256 校验值
 * @param buildTime 构建完成时间
 * @author laosuye
 */
public record ReleaseArtifactOptionResponse(Long artifactId, String taskNo, String artifactName, String artifactType,
        Long fileSize, String sha256, LocalDateTime buildTime) {
}