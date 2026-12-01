package com.laosuye.verflow.modules.build.service;

import com.laosuye.verflow.common.support.LogTextSanitizer;
import com.laosuye.verflow.modules.build.dto.BuildTaskLogResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.springframework.stereotype.Service;

/** 打包日志服务，提供脱敏写入及带上限的偏移量读取。 @author laosuye */
@Service
public class BuildLogService {
    private static final int MAX_READ_BYTES = 64 * 1024;
    /** 将服务端事件追加至受控日志文件；落盘前先剥离终端控制序列并做敏感信息掩码。 */
    public synchronized void append(Path logFile, String message) throws IOException {
        Files.createDirectories(logFile.getParent());
        String sanitized = LogTextSanitizer.sanitize(message)
                .replaceAll("(?i)(password|token|authorization|private.?key)\\s*[:=]\\s*\\S+", "$1=***");
        Files.writeString(logFile, sanitized + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
    /** 读取日志增量，限制单次内容以避免接口和前端内存膨胀。 */
    public BuildTaskLogResponse read(Path logFile, long offset, boolean finished) throws IOException {
        if (offset < 0) throw new IllegalArgumentException("日志偏移量不能小于0");
        if (!Files.exists(logFile)) return new BuildTaskLogResponse(offset, offset, finished, "");
        long size = Files.size(logFile);
        long begin = Math.min(offset, size);
        int length = (int) Math.min(MAX_READ_BYTES, size - begin);
        if (length <= 0) return new BuildTaskLogResponse(begin, begin, finished, "");
        byte[] bytes = new byte[length];
        int total = 0;
        try (var channel = Files.newByteChannel(logFile, StandardOpenOption.READ)) {
            channel.position(begin);
            var buffer = java.nio.ByteBuffer.wrap(bytes);
            // 单次 read 不保证读满，循环读取避免返回尾部补零的脏数据
            while (total < length) {
                int read = channel.read(buffer);
                if (read <= 0) break;
                total += read;
            }
        }
        if (total <= 0) return new BuildTaskLogResponse(begin, begin, finished, "");
        boolean reachedEnd = begin + total >= size;
        // 未到文件末尾时回退到最后一个换行，避免把多字节字符或半行日志切给前端
        if (!reachedEnd) {
            int lastNewline = -1;
            for (int index = total - 1; index >= 0; index--) {
                if (bytes[index] == '\n') {
                    lastNewline = index;
                    break;
                }
            }
            if (lastNewline >= 0) total = lastNewline + 1;
        }
        return new BuildTaskLogResponse(begin, begin + total, finished && begin + total >= size,
                // 兼容升级前已落盘的日志:读取时再清洗一次,历史记录也不会出现控制序列乱码
                LogTextSanitizer.sanitize(new String(bytes, 0, total, StandardCharsets.UTF_8)));
    }
}
