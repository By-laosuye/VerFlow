package com.laosuye.verflow.modules.deployment.dto;

/** 发布配置已选择的目标主机响应。 @author laosuye */
public record DeploymentConfigHostResponse(Long id, String hostName, String hostAddress, Integer sshPort) { }
