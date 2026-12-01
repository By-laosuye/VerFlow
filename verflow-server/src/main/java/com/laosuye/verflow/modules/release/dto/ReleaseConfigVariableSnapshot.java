package com.laosuye.verflow.modules.release.dto;

/**
 * 发布配置受控参数快照,按参数键固化配置时的取值。
 *
 * @param variableKey 受控参数键
 * @param valueType 参数类型
 * @param plainValue 非敏感参数值
 * @param sortOrder 参数展示顺序
 * @author laosuye
 */
public record ReleaseConfigVariableSnapshot(String variableKey, String valueType, String plainValue,
        Integer sortOrder) {
}