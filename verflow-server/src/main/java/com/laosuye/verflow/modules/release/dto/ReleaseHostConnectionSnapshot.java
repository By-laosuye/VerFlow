package com.laosuye.verflow.modules.release.dto;

/**
 * 发布申请主机连接快照,写入 release_application_host.host_snapshot_json 供后续执行使用。
 * 仅保存非敏感连接信息,密码与私钥由主机凭证服务在执行时单独解密。
 *
 * @param hostName 主机名称
 * @param hostAddress 主机地址
 * @param sshPort SSH 端口
 * @param loginUser 登录账号名,不含密码
 * @param loginType 登录方式:PASSWORD-密码,PRIVATE_KEY-私钥
 * @author laosuye
 */
public record ReleaseHostConnectionSnapshot(String hostName, String hostAddress, Integer sshPort, String loginUser,
        String loginType) {
}