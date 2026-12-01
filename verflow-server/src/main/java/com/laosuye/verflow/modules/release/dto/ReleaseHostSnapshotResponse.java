package com.laosuye.verflow.modules.release.dto;

/**
 * 发布申请目标主机响应,用于列表页发布范围摘要与悬浮明细。
 *
 * @param hostId 主机主键
 * @param hostName 主机名称快照
 * @param hostAddress 主机地址快照
 * @param sshPort SSH 端口快照
 * @author laosuye
 */
public record ReleaseHostSnapshotResponse(Long hostId, String hostName, String hostAddress, Integer sshPort) {
}