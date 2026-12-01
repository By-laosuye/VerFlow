package com.laosuye.verflow.modules.build.dto;

/** 受控制品响应，不暴露物理存储路径。 @author laosuye */
public record BuildArtifactResponse(Long id, String artifactName, String artifactType, Long fileSize, String sha256,
        String status) { }
