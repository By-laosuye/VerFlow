package com.laosuye.verflow.modules.host.dto;

/**
 * 主机列表与详情返回数据，不包含密码、私钥及其加密材料。
 *
 * @param id 主键
 * @param hostName 主机名称
 * @param hostGroupId 所属分组主键
 * @param hostAddress 主机 IP 地址或主机名
 * @param sshPort SSH 端口
 * @param loginUser SSH 登录用户名
 * @param loginType 登录方式
 * @param secretConfigured 是否已配置密码或私钥
 * @param tempDirectory 远端临时目录
 * @param remark 备注
 * @param status 主机状态
 * @author laosuye
 */
public record HostResponse(
        Long id,
        String hostName,
        Long hostGroupId,
        String hostAddress,
        Integer sshPort,
        String loginUser,
        String loginType,
        boolean secretConfigured,
        String tempDirectory,
        String remark,
        Integer status) {
}
