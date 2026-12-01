package com.laosuye.verflow.modules.release.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import com.laosuye.verflow.modules.release.dto.ReleasePackageSnapshot;
import com.laosuye.verflow.modules.release.dto.ReleasePackageUploadResponse;
import com.laosuye.verflow.modules.release.enums.PackageSourceType;
import com.laosuye.verflow.modules.system.entity.SystemConfig;
import com.laosuye.verflow.modules.system.mapper.SystemConfigMapper;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 发布包受控存储服务,负责上传落盘、扩展名与大小校验、SHA-256 计算和受控路径解析。
 * 所有读写均限制在全局构建根目录下的 releases 目录内,落盘文件名一律由服务端生成。
 *
 * @author laosuye
 */
@Service
public class ReleasePackageStorageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleasePackageStorageService.class);
    /** 发布包大小上限对应的全局配置键,单位 MB。 */
    private static final String MAX_PACKAGE_SIZE_KEY = "RELEASE_PACKAGE_MAX_SIZE_MB";
    /** 未配置上限时使用的默认发布包大小上限:512MB。 */
    private static final long DEFAULT_MAX_PACKAGE_SIZE_BYTES = 512L * 1024 * 1024;
    /** 受控发布包根目录,相对全局构建根目录。 */
    private static final String PACKAGE_ROOT_DIRECTORY = "releases/packages";
    /** 上传载荷固定文件名前缀,避免使用用户提供的文件名落盘。 */
    private static final String PAYLOAD_FILE_PREFIX = "payload";
    /** 上传包原始文件名固定记录文件名,仅用于页面展示。 */
    private static final String SOURCE_NAME_FILE_NAME = "source-name.txt";
    /** 上传令牌只接受服务端生成的小写十六进制字符串。 */
    private static final Pattern SAFE_UPLOAD_TOKEN = Pattern.compile("^[a-f0-9]{32}$");
    /** 支持的应用类型集合。 */
    private static final Set<String> SUPPORTED_APPLICATION_TYPES = Set.of("ZIP", "JAR", "WAR");
    /** 原始文件名最大长度。 */
    private static final int MAX_PACKAGE_NAME_LENGTH = 180;
    /** SHA-256 流式读取缓冲区大小。 */
    private static final int DIGEST_BUFFER_SIZE = 8192;

    /** 全局系统配置数据访问对象,用于读取发布包大小上限。 */
    @Resource
    private SystemConfigMapper systemConfigMapper;
    /** 受控目录服务,复用构建根目录与路径穿越校验。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;

    /**
     * 保存上传的发布包,校验扩展名与大小后写入受控目录并计算校验值。
     *
     * @param file 上传文件
     * @param applicationType 应用类型,决定允许的扩展名
     * @return 上传结果,包含受控上传令牌与校验信息
     */
    public ReleasePackageUploadResponse store(MultipartFile file, String applicationType) {
        String normalizedType = normalizeApplicationType(applicationType);
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("上传的发布包内容为空");
        String packageName = sanitizePackageName(file.getOriginalFilename());
        ensureExtension(packageName, normalizedType);
        long maxBytes = resolveMaxPackageSizeBytes();
        if (file.getSize() > maxBytes) throw new IllegalArgumentException("发布包超过大小上限:" + maxBytes / 1024 / 1024 + "MB");
        String uploadToken = UUID.randomUUID().toString().replace("-", "");
        Path directory = resolvePackageDirectory(uploadToken);
        Path payload = resolvePayload(directory, normalizedType);
        try {
            Files.createDirectories(directory);
            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, payload, StandardCopyOption.REPLACE_EXISTING);
            }
            // 落盘后以实际字节为准复核大小,不依赖请求头声明的文件大小。
            long size = Files.size(payload);
            if (size > maxBytes) {
                deleteQuietly(directory);
                throw new IllegalArgumentException("发布包超过大小上限:" + maxBytes / 1024 / 1024 + "MB");
            }
            writeSourceName(directory, packageName);
            String sha256 = sha256(payload);
            LOGGER.info("保存上传发布包 uploadToken={} packageName={} packageSize={}", uploadToken, packageName, size);
            return new ReleasePackageUploadResponse(uploadToken, packageName, size, sha256,
                    PackageSourceType.UPLOAD.getCode());
        } catch (IOException exception) {
            deleteQuietly(directory);
            LOGGER.error("保存上传发布包失败 uploadToken={} packageName={}", uploadToken, packageName, exception);
            throw new IllegalStateException("发布包保存失败,请稍后重试", exception);
        }
    }

    /**
     * 读取上传包快照并复核实际大小与校验值,防止落盘文件在保存申请前被替换。
     *
     * @param uploadToken 上传令牌
     * @param applicationType 应用类型,必须与上传时的类型一致
     * @return 发布包快照
     */
    public ReleasePackageSnapshot readUploadedPackage(String uploadToken, String applicationType) {
        String normalizedType = normalizeApplicationType(applicationType);
        if (uploadToken == null || !SAFE_UPLOAD_TOKEN.matcher(uploadToken.trim()).matches()) {
            throw new IllegalArgumentException("发布包上传标识不合法,请重新上传");
        }
        Path directory = resolvePackageDirectory(uploadToken.trim());
        Path payload = resolvePayload(directory, normalizedType);
        if (!Files.isRegularFile(payload)) throw new IllegalArgumentException("上传的发布包不存在,请重新上传");
        long size;
        String sha256;
        try {
            size = Files.size(payload);
            sha256 = sha256(payload);
        } catch (IOException exception) {
            LOGGER.error("读取上传发布包失败 uploadToken={}", uploadToken, exception);
            throw new IllegalStateException("读取上传的发布包失败,请重新上传", exception);
        }
        return new ReleasePackageSnapshot(readSourceName(directory), relativePath(payload), size, sha256);
    }

    /**
     * 校验已归档的发布包仍然存在且扩展名与应用类型一致,用于复用打包产物和历史包。
     *
     * @param packagePath 相对受控制品根目录的存储路径
     * @param applicationType 应用类型
     * @return 文件可用时返回 true
     */
    public boolean exists(String packagePath, String applicationType) {
        String normalizedType = normalizeApplicationType(applicationType);
        if (packagePath == null || packagePath.isBlank()) return false;
        try {
            Path file = resolveControlledFile(packagePath);
            return Files.isRegularFile(file)
                    && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("." + extensionOf(normalizedType));
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("发布包存储路径不可用 packagePath={} message={}", packagePath, exception.getMessage());
            return false;
        }
    }

    /**
     * 将受控相对路径解析到全局构建根目录内,拒绝绝对路径和路径穿越。
     *
     * @param packagePath 相对受控制品根目录的存储路径
     * @return 受控绝对路径
     */
    public Path resolveControlledFile(String packagePath) {
        return buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(), packagePath);
    }

    /** 构造上传令牌对应的受控目录,令牌必须符合平台生成规则。 */
    private Path resolvePackageDirectory(String uploadToken) {
        if (uploadToken == null || !SAFE_UPLOAD_TOKEN.matcher(uploadToken).matches()) {
            throw new IllegalArgumentException("发布包上传标识不合法");
        }
        Path releasesRoot = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(),
                PACKAGE_ROOT_DIRECTORY);
        return buildWorkspaceService.resolveWithin(releasesRoot, uploadToken);
    }

    /** 获取上传载荷文件路径,扩展名由应用类型决定,不使用用户提供的文件名。 */
    private Path resolvePayload(Path directory, String applicationType) {
        return buildWorkspaceService.resolveWithin(directory, PAYLOAD_FILE_PREFIX + "." + extensionOf(applicationType));
    }

    /** 读取上传时的原始文件名,记录缺失时回退为载荷文件名。 */
    private String readSourceName(Path directory) {
        Path sourceNameFile = directory.resolve(SOURCE_NAME_FILE_NAME);
        try {
            if (Files.isRegularFile(sourceNameFile)) {
                String stored = Files.readString(sourceNameFile, StandardCharsets.UTF_8).trim();
                if (!stored.isEmpty()) return stored;
            }
        } catch (IOException exception) {
            LOGGER.warn("读取发布包原始文件名失败 directory={}", directory, exception);
        }
        return PAYLOAD_FILE_PREFIX;
    }

    /** 记录上传时的原始文件名,仅用于发布包展示。 */
    private void writeSourceName(Path directory, String packageName) throws IOException {
        Files.writeString(directory.resolve(SOURCE_NAME_FILE_NAME), packageName, StandardCharsets.UTF_8);
    }

    /** 规范化并清洗原始文件名,只保留文件名部分并拒绝控制字符。 */
    private String sanitizePackageName(String originalName) {
        if (originalName == null || originalName.isBlank()) throw new IllegalArgumentException("请选择要上传的发布包文件");
        String name = originalName.replace('\\', '/');
        int lastSeparator = name.lastIndexOf('/');
        if (lastSeparator >= 0) name = name.substring(lastSeparator + 1);
        name = name.replaceAll("\\p{Cntrl}", "").trim();
        if (name.isEmpty() || name.length() > MAX_PACKAGE_NAME_LENGTH) {
            throw new IllegalArgumentException("发布包文件名不合法或超过" + MAX_PACKAGE_NAME_LENGTH + "个字符");
        }
        return name;
    }

    /** 校验发布包扩展名与应用类型匹配。 */
    private void ensureExtension(String packageName, String applicationType) {
        String expectedExtension = "." + extensionOf(applicationType);
        if (!packageName.toLowerCase(Locale.ROOT).endsWith(expectedExtension)) {
            throw new IllegalArgumentException("发布包扩展名必须为" + expectedExtension + ",当前应用类型为" + applicationType);
        }
    }

    /** 将应用类型转换为允许的发布包扩展名。 */
    private String extensionOf(String applicationType) {
        return applicationType.toLowerCase(Locale.ROOT);
    }

    /** 规范化应用类型,非法类型直接拒绝,避免写入未知扩展名。 */
    private String normalizeApplicationType(String applicationType) {
        String normalized = applicationType == null ? "" : applicationType.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_APPLICATION_TYPES.contains(normalized)) {
            throw new IllegalArgumentException("应用类型不合法,仅支持 ZIP、JAR、WAR");
        }
        return normalized;
    }

    /** 读取发布包大小上限,未配置或配置非法时使用默认值。 */
    private long resolveMaxPackageSizeBytes() {
        SystemConfig config = systemConfigMapper.selectOne(Wrappers.<SystemConfig>lambdaQuery()
                .eq(SystemConfig::getConfigKey, MAX_PACKAGE_SIZE_KEY));
        if (config == null || config.getConfigValue() == null || config.getConfigValue().isBlank()) {
            return DEFAULT_MAX_PACKAGE_SIZE_BYTES;
        }
        try {
            long megabytes = Long.parseLong(config.getConfigValue().trim());
            return megabytes > 0 ? megabytes * 1024 * 1024 : DEFAULT_MAX_PACKAGE_SIZE_BYTES;
        } catch (NumberFormatException exception) {
            LOGGER.warn("发布包大小上限配置格式非法,改用默认值 configValue={}", config.getConfigValue());
            return DEFAULT_MAX_PACKAGE_SIZE_BYTES;
        }
    }

    /** 流式计算文件 SHA-256,避免大文件一次性读入内存。 */
    private String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[DIGEST_BUFFER_SIZE];
            try (InputStream inputStream = Files.newInputStream(file)) {
                int read;
                while ((read = inputStream.read(buffer)) > 0) digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", exception);
        }
    }

    /** 将受控绝对路径转换为相对构建根目录的存储路径,统一使用正斜杠。 */
    private String relativePath(Path file) {
        Path root = buildWorkspaceService.getWorkspaceRoot();
        return root.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    /** 清理失败时残留的上传目录,清理异常不影响原始错误返回。 */
    private void deleteQuietly(Path directory) {
        try {
            if (directory != null) buildWorkspaceService.deleteRecursively(directory);
        } catch (IOException exception) {
            LOGGER.warn("清理上传发布包目录失败 directory={}", directory, exception);
        }
    }
}