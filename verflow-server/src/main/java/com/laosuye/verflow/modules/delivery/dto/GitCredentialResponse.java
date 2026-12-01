package com.laosuye.verflow.modules.delivery.dto;

/**
 * Git 凭证脱敏返回数据，包含可编辑的登录名，不包含密文、初始化向量或明文。
 *
 * @param id 主键
 * @param credentialName 凭证名称
 * @param credentialType 凭证类型
 * @param loginName Git 登录用户名
 * @param secretConfigured 是否已经配置敏感内容
 * @param status 凭证状态
 * @param remark 凭证备注
 * @author laosuye
 */
public record GitCredentialResponse(
        Long id,
        String credentialName,
        String credentialType,
        String loginName,
        boolean secretConfigured,
        Integer status,
        String remark) {
}
