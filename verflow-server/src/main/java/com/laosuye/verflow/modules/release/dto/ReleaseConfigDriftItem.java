package com.laosuye.verflow.modules.release.dto;

/**
 * 发布配置漂移项：对比发布申请固化的配置快照与当前发布配置的单项差异。
 *
 * @param label 差异项名称，例如「关联数据库」
 * @param snapshotValue 提交申请时的快照值
 * @param currentValue 当前发布配置的实际值
 * @author laosuye
 */
public record ReleaseConfigDriftItem(String label, String snapshotValue, String currentValue) {
}
