package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.common.support.LogTextSanitizer;
import com.laosuye.verflow.modules.build.dto.BuildTaskLogResponse;
import com.laosuye.verflow.modules.build.service.BuildLogService;
import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 发布执行日志服务,负责受控日志路径推导、带主机与步骤前缀的脱敏写入、增量读取与日志归档。
 * 每条执行在全局构建根目录下拥有独立目录 release-tasks/{执行编号}/,
 * 其中 release.log 为发布执行日志、build.log 为在线打包原始日志(存在时),
 * 目录长期保留,成功或失败后都可以在页面上回看与下载。
 * 写入前复用构建日志的敏感信息掩码规则,读取时按偏移量限制单次返回长度。
 *
 * @author laosuye
 */
@Service
public class ReleaseLogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseLogService.class);
    /** 日志目录键白名单:发布版本号或执行编号,只允许字母数字与 . _ -,防止日志路径被外部构造。 */
    private static final Pattern SAFE_LOG_KEY = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");
    /** 发布日志相对全局构建根目录的目录名。 */
    private static final String LOG_DIRECTORY = "release-tasks";
    /** 发布日志固定文件名。 */
    private static final String LOG_FILE_NAME = "release.log";
    /** 在线打包原始日志的归档文件名。 */
    private static final String BUILD_LOG_FILE_NAME = "build.log";
    /** 日志行时间前缀格式。 */
    private static final DateTimeFormatter LOG_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 单条日志文本上限,超长命令输出按行截断,避免单行淹没整份执行日志。 */
    private static final int MAX_LINE_LENGTH = 1200;

    /** 受控目录服务,复用构建根目录与路径穿越校验。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;
    /** 构建日志服务,复用脱敏写入和按偏移量读取能力。 */
    @Autowired
    private BuildLogService buildLogService;

    /**
     * 推导发布日志目录键:优先使用发布版本号,版本号缺失时回退执行编号。
     * 日志目录、在线打包归档与界面展示统一按版本号命名,便于按版本定位一次发布的全部产物。
     *
     * @param versionNo 发布版本号
     * @param executionNo 执行编号,版本号缺失时的兜底值
     * @return 可用于日志目录的键
     */
    public static String logKey(String versionNo, String executionNo) {
        if (versionNo != null && !versionNo.isBlank()) return versionNo.trim();
        return executionNo;
    }

    /**
     * 推导发布日志相对全局构建根目录的存储路径,写入 release_application.log_file_path。
     *
     * @param logKey 日志目录键,取发布版本号
     * @return 受控相对路径
     */
    public String relativeLogPath(String logKey) {
        return LOG_DIRECTORY + "/" + requireLogKey(logKey) + "/" + LOG_FILE_NAME;
    }

    /**
     * 将日志目录键解析为受控日志文件绝对路径,路径始终位于发布日志目录内。
     *
     * @param logKey 日志目录键,取发布版本号
     * @return 受控日志文件路径
     */
    public Path resolveLogFile(String logKey) {
        Path root = buildWorkspaceService.getWorkspaceRoot();
        return buildWorkspaceService.resolveWithin(root, relativeLogPath(logKey));
    }

    /**
     * 解析本次执行的日志目录,目录内包含发布日志与归档的构建日志。
     *
     * @param logKey 日志目录键,取发布版本号
     * @return 受控日志目录
     */
    public Path resolveLogDirectory(String logKey) {
        return buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(),
                LOG_DIRECTORY + "/" + requireLogKey(logKey));
    }

    /**
     * 在发布日志所在目录下解析构建日志,历史记录按执行编号归档时同样能定位。
     *
     * @param releaseLogFile 发布日志文件
     * @return 同目录下的构建日志文件
     */
    public Path resolveBuildLogFileIn(Path releaseLogFile) {
        return releaseLogFile.toAbsolutePath().normalize().getParent().resolve(BUILD_LOG_FILE_NAME);
    }

    /**
     * 把在线打包的原始构建日志归档到本次执行目录,便于发布结束后单独下载排查。
     *
     * @param releaseLogFile 发布日志文件,归档目录与其同级
     * @param buildLogFile 构建任务日志文件
     * @throws IOException 复制失败
     */
    public void archiveBuildLog(Path releaseLogFile, Path buildLogFile) throws IOException {
        if (releaseLogFile == null || buildLogFile == null || !Files.isRegularFile(buildLogFile)) return;
        Path target = resolveBuildLogFileIn(releaseLogFile);
        Files.createDirectories(target.getParent());
        Files.copy(buildLogFile, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * 读取日志全文,超出上限时返回尾部内容,保证页面始终能拿到最近的完整记录。
     *
     * @param logFile 受控日志文件
     * @param maxBytes 单次返回的最大字节数
     * @return 日志内容、文件总大小与是否被截断
     * @throws IOException 日志读取失败
     */
    public LogContent readFull(Path logFile, long maxBytes) throws IOException {
        if (logFile == null || !Files.isRegularFile(logFile)) return new LogContent("", 0L, false);
        long size = Files.size(logFile);
        long begin = Math.max(0L, size - Math.max(maxBytes, 1L));
        int length = (int) Math.min(size - begin, Math.max(maxBytes, 1L));
        if (length <= 0) return new LogContent("", size, false);
        byte[] bytes = new byte[length];
        int total = 0;
        try (SeekableByteChannel channel = Files.newByteChannel(logFile, StandardOpenOption.READ)) {
            channel.position(begin);
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (total < length) {
                int read = channel.read(buffer);
                if (read <= 0) break;
                total += read;
            }
        }
        if (total <= 0) return new LogContent("", size, begin > 0);
        // 从中间开始读取时丢弃第一个不完整的行,避免页面出现半行或乱码
        int from = 0;
        if (begin > 0) {
            int firstNewline = -1;
            for (int index = 0; index < total; index++) {
                if (bytes[index] == '\n') {
                    firstNewline = index;
                    break;
                }
            }
            from = firstNewline >= 0 ? firstNewline + 1 : total;
        }
        String content = new String(bytes, from, total - from, StandardCharsets.UTF_8);
        // 兼容升级前已落盘的日志:全文读取时再清洗一次,避免页面出现 [32m 之类的控制序列
        return new LogContent(LogTextSanitizer.sanitize(content), size, begin + from > 0);
    }

    /**
     * 删除一次发布的全部日志,同时覆盖按版本号命名与升级前按执行编号命名的目录。
     *
     * @param versionNo 发布版本号
     * @param executionNo 执行编号
     * @throws IOException 目录仍被占用时抛出
     */
    public void deleteApplicationLogs(String versionNo, String executionNo) throws IOException {
        deleteLogDirectoryQuietly(versionNo);
        if (executionNo != null && !executionNo.equals(versionNo)) deleteLogDirectoryQuietly(executionNo);
    }

    /** 删除单个日志目录;键缺失或格式非法时跳过,避免清理动作被脏数据阻断。 */
    private void deleteLogDirectoryQuietly(String logKey) throws IOException {
        if (logKey == null || logKey.isBlank() || !SAFE_LOG_KEY.matcher(logKey).matches()) return;
        buildWorkspaceService.deleteRecursively(resolveLogDirectory(logKey));
    }

    /**
     * 追加一条发布日志,自动附加时间、主机地址与步骤编码前缀。
     *
     * @param logFile 受控日志文件
     * @param hostAddress 目标主机地址,全局日志可为空
     * @param stepCode 步骤编码,全局日志可为空
     * @param message 日志内容,不得包含密码、私钥或 Token
     */
    public void append(Path logFile, String hostAddress, String stepCode, String message) {
        if (logFile == null) return;
        StringBuilder line = new StringBuilder(lineHeader(hostAddress, stepCode));
        line.append(message);
        try {
            buildLogService.append(logFile, line.toString());
        } catch (IOException exception) {
            // 日志写入属于旁路能力,失败只告警不中断发布,但必须记录完整堆栈便于定位
            LOGGER.error("发布日志写入失败 logFile={} message={}", logFile, message, exception);
        }
    }

    /**
     * 追加一段多行日志,每一行都补齐时间、主机与步骤前缀,并统一做单行长度截断。
     * 整块内容一次性写入,避免构建日志镜像时逐行打开文件造成额外磁盘开销。
     * 用于同步构建输出、脚本输出和远端命令输出,保证日志时间线可读、可追踪。
     *
     * @param logFile 受控日志文件
     * @param hostAddress 目标主机地址,全局日志可为空
     * @param stepCode 步骤编码,全局日志可为空
     * @param prefix 行首标记,例如构建日志前缀,可为空
     * @param content 多行文本
     */
    public void appendBlock(Path logFile, String hostAddress, String stepCode, String prefix, String content) {
        if (logFile == null || content == null || content.isEmpty()) return;
        String header = lineHeader(hostAddress, stepCode) + (prefix == null ? "" : prefix);
        StringBuilder block = new StringBuilder();
        // 先剥离控制序列再拆行,避免只剩颜色码的行被当成有效内容写入
        for (String rawLine : LogTextSanitizer.sanitize(content).split("\n")) {
            String line = rawLine.stripTrailing();
            if (line.isEmpty()) continue;
            if (!block.isEmpty()) block.append(System.lineSeparator());
            block.append(header).append(truncate(line));
        }
        if (block.isEmpty()) return;
        try {
            buildLogService.append(logFile, block.toString());
        } catch (IOException exception) {
            LOGGER.error("发布日志块写入失败 logFile={}", logFile, exception);
        }
    }

    /**
     * 按偏移量读取增量日志。
     *
     * @param logFile 受控日志文件
     * @param offset 客户端已读取的字节偏移量
     * @param finished 申请是否已进入终态
     * @return 增量日志内容与下一个偏移量
     * @throws IOException 日志文件读取失败
     */
    public BuildTaskLogResponse read(Path logFile, long offset, boolean finished) throws IOException {
        return buildLogService.read(logFile, offset, finished);
    }

    /** 校验日志目录键格式,非法键直接拒绝,避免日志路径越界。 */
    private String requireLogKey(String logKey) {
        if (logKey == null || !SAFE_LOG_KEY.matcher(logKey).matches()) {
            throw new IllegalArgumentException("发布日志目录标识格式非法");
        }
        return logKey;
    }

    /** 截断超长单行,保留尾部关键信息(第三方工具通常把结论输出在行尾)。 */
    private String truncate(String line) {
        if (line.length() <= MAX_LINE_LENGTH) return line;
        return "…" + line.substring(line.length() - MAX_LINE_LENGTH);
    }

    /** 构造单行日志头:时间 + 主机地址 + 步骤编码。 */
    private String lineHeader(String hostAddress, String stepCode) {
        StringBuilder header = new StringBuilder(LocalDateTime.now().format(LOG_TIME_FORMAT));
        if (hostAddress != null && !hostAddress.isBlank()) header.append(" [").append(hostAddress).append(']');
        if (stepCode != null && !stepCode.isBlank()) header.append(" [").append(stepCode).append(']');
        return header.append(' ').toString();
    }

    /**
     * 日志全文内容。
     *
     * @param content 日志文本
     * @param size 日志文件总字节数
     * @param truncated 是否只返回了尾部内容
     */
    public record LogContent(String content, long size, boolean truncated) {
    }
}
