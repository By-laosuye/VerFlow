package com.laosuye.verflow.modules.build.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.build.dto.BuildArtifactResponse;
import com.laosuye.verflow.modules.build.dto.BuildTaskSnapshot;
import com.laosuye.verflow.modules.build.entity.BuildArtifact;
import com.laosuye.verflow.modules.build.entity.BuildTask;
import com.laosuye.verflow.modules.build.mapper.BuildArtifactMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

/**
 * 构建制品收集、归档、下载和受控删除服务。 @author laosuye
 */
@Service
public class BuildArtifactService {
    @jakarta.annotation.Resource
    private BuildArtifactMapper buildArtifactMapper;
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;

    /**
     * 按任务快照收集产物、归档并持久化完整性信息。
     */
    public BuildArtifact archive(BuildTask task, BuildTaskSnapshot snapshot, Path source, Path staging) throws IOException {
        Path artifactSource = resolveArtifactSource(source, snapshot.artifactSourcePath());
        if (!Files.exists(artifactSource))
            throw new IllegalStateException("未找到构建产物：" + snapshot.artifactSourcePath());
        String artifactName = resolveArtifactName(task, snapshot);
        Path stagingFile = buildWorkspaceService.resolveWithin(staging, artifactName);
        if ("DIRECTORY_TO_ZIP".equals(snapshot.artifactPackagingMode())) {
            if (!Files.isDirectory(artifactSource) || !"ZIP".equals(snapshot.applicationType()))
                throw new IllegalStateException("目录压缩仅支持 ZIP 应用目录产物");
            zipDirectory(artifactSource, stagingFile);
        } else {
            verifyFileType(artifactSource, snapshot.applicationType());
            Files.copy(artifactSource, stagingFile, StandardCopyOption.REPLACE_EXISTING);
        }
        Path stored = buildWorkspaceService.archive(stagingFile, task.getTaskNo(), artifactName);
        BuildArtifact artifact = new BuildArtifact();
        artifact.setBuildTaskId(task.getId());
        artifact.setApplicationId(task.getApplicationId());
        artifact.setArtifactName(artifactName);
        artifact.setArtifactType(snapshot.applicationType());
        artifact.setStoragePath(buildWorkspaceService.getWorkspaceRoot().relativize(stored).toString().replace('\\', '/'));
        artifact.setFileSize(Files.size(stored));
        artifact.setSha256(sha256(stored));
        artifact.setStatus("AVAILABLE");
        buildArtifactMapper.insert(artifact);
        return artifact;
    }

    /**
     * 查询任务制品并转换为前端可展示数据。
     */
    public List<BuildArtifactResponse> listResponses(Long taskId) {
        return buildArtifactMapper.selectList(Wrappers.<BuildArtifact>lambdaQuery().eq(BuildArtifact::getBuildTaskId, taskId)).stream().map(this::toResponse).toList();
    }

    /**
     * 返回可下载的制品资源，校验状态与物理路径均处于受控目录。
     */
    public Resource getDownload(Long artifactId) {
        BuildArtifact artifact = buildArtifactMapper.selectById(artifactId);
        if (artifact == null || !"AVAILABLE".equals(artifact.getStatus()))
            throw new IllegalArgumentException("制品不存在或不可下载");
        Path path = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(), artifact.getStoragePath());
        if (!Files.isRegularFile(path)) throw new IllegalStateException("制品文件不存在，请联系管理员处理");
        return new FileSystemResource(path);
    }

    /**
     * 删除任务关联制品的受控文件和记录；任一文件失败即抛出，避免伪造删除成功。
     */
    public void deleteByTaskId(Long taskId) throws IOException {
        for (BuildArtifact artifact : buildArtifactMapper.selectList(Wrappers.<BuildArtifact>lambdaQuery().eq(BuildArtifact::getBuildTaskId, taskId))) {
            Path path = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(), artifact.getStoragePath());
            Files.deleteIfExists(path);
            buildArtifactMapper.deleteById(artifact.getId());
        }
    }

    private BuildArtifactResponse toResponse(BuildArtifact artifact) {
        return new BuildArtifactResponse(artifact.getId(), artifact.getArtifactName(), artifact.getArtifactType(), artifact.getFileSize(), artifact.getSha256(), artifact.getStatus());
    }

    /**
     * 仅允许路径最后一段的单个通配符，且必须唯一命中，避免收集任意文件。
     */
    private Path resolveArtifactSource(Path source, String artifactSourcePath) throws IOException {
        Path requested = buildWorkspaceService.resolveWithin(source, artifactSourcePath);
        if (!artifactSourcePath.contains("*")) return requested;
        Path parent = requested.getParent();
        String pattern = requested.getFileName().toString();
        if (parent == null || !Files.isDirectory(parent)) throw new IllegalStateException("构建产物目录不存在");
        try (var stream = Files.newDirectoryStream(parent, pattern)) {
            List<Path> matches = new java.util.ArrayList<>();
            for (Path candidate : stream) matches.add(candidate);
            if (matches.size() != 1) throw new IllegalStateException("产物通配符必须且只能匹配一个文件");
            return matches.getFirst();
        }
    }

    private void verifyFileType(Path file, String applicationType) {
        if (!Files.isRegularFile(file)) throw new IllegalStateException("构建产物必须是单个文件");
        String name = file.getFileName().toString().toLowerCase();
        String suffix = "JAR".equals(applicationType) ? ".jar" : "WAR".equals(applicationType) ? ".war" : ".zip";
        if (!name.endsWith(suffix)) throw new IllegalStateException("构建产物类型与应用类型不匹配");
    }

    private String resolveArtifactName(BuildTask task, BuildTaskSnapshot snapshot) {
        String commit = task.getCommitId() == null ? "unknown" : task.getCommitId().substring(0, Math.min(12, task.getCommitId().length()));
        String result = snapshot.artifactNameRule().replace("${applicationCode}", snapshot.applicationCode()).replace("${environmentCode}", snapshot.environmentCode())
                .replace("${buildDate}", LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)).replace("${taskNo}", task.getTaskNo()).replace("${sourceCommit}", commit);
        if (!result.matches("^[A-Za-z0-9._-]{1,255}$"))
            throw new IllegalStateException("制品名称规则解析后包含非法字符");
        if (!result.toLowerCase().endsWith("." + snapshot.applicationType().toLowerCase()))
            result += "." + snapshot.applicationType().toLowerCase();
        return result;
    }

    private void zipDirectory(Path directory, Path target) throws IOException {
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(target)); var walk = Files.walk(directory)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                Path relative = directory.relativize(file);
                output.putNextEntry(new ZipEntry(relative.toString().replace('\\', '/')));
                Files.copy(file, output);
                output.closeEntry();
            }
        }
    }

    private String sha256(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            input.transferTo(new java.io.OutputStream() {
                @Override
                public void write(int value) {
                    digest.update((byte) value);
                }

                @Override
                public void write(byte[] bytes, int offset, int length) {
                    digest.update(bytes, offset, length);
                }
            });
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", exception);
        }
    }
}
