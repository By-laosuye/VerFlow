package com.laosuye.verflow.modules.build.controller;

import com.laosuye.verflow.modules.build.entity.BuildArtifact;
import com.laosuye.verflow.modules.build.mapper.BuildArtifactMapper;
import com.laosuye.verflow.modules.build.service.BuildArtifactService;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 构建制品下载接口，仅以制品主键定位平台受控文件。 @author laosuye
 */
@RestController
@RequestMapping("/api/build-artifacts")
public class BuildArtifactController {


    @Autowired
    private BuildArtifactService buildArtifactService;


    @jakarta.annotation.Resource
    private BuildArtifactMapper buildArtifactMapper;


    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable Long id) {
        BuildArtifact artifact = buildArtifactMapper.selectById(id);
        if (artifact == null) throw new IllegalArgumentException("制品不存在或已删除");
        Resource resource = buildArtifactService.getDownload(id);
        String encoded = URLEncoder.encode(artifact.getArtifactName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded).body(resource);
    }
}
