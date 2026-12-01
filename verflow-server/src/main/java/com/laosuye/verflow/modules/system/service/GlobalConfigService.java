package com.laosuye.verflow.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigRequest;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigResponse;
import com.laosuye.verflow.modules.system.dto.BuildWorkspaceCheckResponse;
import com.laosuye.verflow.modules.system.entity.SystemConfig;
import com.laosuye.verflow.modules.system.mapper.SystemConfigMapper;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 全局配置服务，当前维护构建临时根目录，后续非敏感平台参数可在同一配置表和页面扩展。
 *
 * @author laosuye
 */
@Service
public class GlobalConfigService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalConfigService.class);
    /** 构建临时根目录对应的全局配置键。 */
    private static final String BUILD_WORKSPACE_ROOT_KEY = "BUILD_WORKSPACE_ROOT";
    /** 构建临时根目录的页面展示说明。 */
    private static final String BUILD_WORKSPACE_ROOT_DESCRIPTION = "平台服务端本机构建临时根目录";

    /** 全局系统配置数据访问对象。 */
    @Resource
    private SystemConfigMapper systemConfigMapper;

    /** 查询当前已保存的构建临时根目录。 */
    public BuildRuntimeConfigResponse getBuildRuntimeConfig() {
        SystemConfig config = findByKey(BUILD_WORKSPACE_ROOT_KEY);
        return new BuildRuntimeConfigResponse(config == null ? null : config.getConfigValue());
    }

    /** 保存构建临时根目录；保存前必须验证当前服务进程可创建和删除检测目录。 */
    @Transactional(rollbackFor = Exception.class)
    public BuildRuntimeConfigResponse saveBuildRuntimeConfig(BuildRuntimeConfigRequest request) {
        Path workspaceRoot = verifyWorkspaceRoot(request.workspaceRoot());
        SystemConfig config = findByKey(BUILD_WORKSPACE_ROOT_KEY);
        if (config == null) {
            config = new SystemConfig();
            config.setConfigKey(BUILD_WORKSPACE_ROOT_KEY);
            config.setConfigValue(workspaceRoot.toString());
            config.setDescription(BUILD_WORKSPACE_ROOT_DESCRIPTION);
            systemConfigMapper.insert(config);
        } else {
            config.setConfigValue(workspaceRoot.toString());
            config.setDescription(BUILD_WORKSPACE_ROOT_DESCRIPTION);
            systemConfigMapper.updateById(config);
        }
        LOGGER.info("保存构建运行目录 workspaceRoot={}", workspaceRoot);
        return new BuildRuntimeConfigResponse(config.getConfigValue());
    }

    /** 使用当前未保存的表单内容检测构建临时根目录是否可用。 */
    public BuildWorkspaceCheckResponse checkBuildWorkspaceRoot(BuildRuntimeConfigRequest request) {
        Path workspaceRoot = verifyWorkspaceRoot(request.workspaceRoot());
        return new BuildWorkspaceCheckResponse(workspaceRoot.toString(), "目录可用");
    }

    /** 按配置键查询未逻辑删除的全局配置。 */
    private SystemConfig findByKey(String configKey) {
        return systemConfigMapper.selectOne(Wrappers.<SystemConfig>lambdaQuery()
                .eq(SystemConfig::getConfigKey, configKey));
    }

    /** 校验绝对路径并实际验证当前服务进程拥有目录读写和删除权限。 */
    private Path verifyWorkspaceRoot(String workspaceRoot) {
        Path normalizedPath = normalizeWorkspaceRoot(workspaceRoot);
        Path probeDirectory = null;
        try {
            Files.createDirectories(normalizedPath);
            probeDirectory = Files.createTempDirectory(normalizedPath, ".verflow-check-");
            Files.delete(probeDirectory);
            return normalizedPath;
        } catch (IOException | SecurityException exception) {
            cleanupProbeDirectory(probeDirectory);
            LOGGER.warn("构建临时根目录检测失败 workspaceRoot={}", normalizedPath, exception);
            throw new IllegalArgumentException("构建临时根目录不可用，请确认目录存在且服务进程具备读写权限");
        }
    }

    /** 规范目录并拒绝相对路径、根目录和父级跳转，避免后续任务越界清理文件。 */
    private Path normalizeWorkspaceRoot(String workspaceRoot) {
        try {
            Path path = Path.of(workspaceRoot.trim());
            if (!path.isAbsolute()) {
                throw new IllegalArgumentException("构建临时根目录必须是服务端本机的绝对路径");
            }
            Path normalizedPath = path.normalize();
            if (!path.equals(normalizedPath)) {
                throw new IllegalArgumentException("构建临时根目录不能包含父级跳转");
            }
            if (normalizedPath.getRoot() == null || normalizedPath.equals(normalizedPath.getRoot())) {
                throw new IllegalArgumentException("构建临时根目录不能设置为磁盘或系统根目录");
            }
            return normalizedPath;
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException("构建临时根目录格式非法");
        }
    }

    /** 清理检测失败时已创建的空目录；清理异常保留完整日志便于运维排查。 */
    private void cleanupProbeDirectory(Path probeDirectory) {
        if (probeDirectory == null) {
            return;
        }
        try {
            Files.deleteIfExists(probeDirectory);
        } catch (IOException exception) {
            LOGGER.warn("清理构建目录检测临时文件失败 probeDirectory={}", probeDirectory, exception);
        }
    }
}
