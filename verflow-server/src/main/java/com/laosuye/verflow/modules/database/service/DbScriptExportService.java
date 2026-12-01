package com.laosuye.verflow.modules.database.service;

import com.laosuye.verflow.modules.database.entity.DbScript;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 数据库脚本导出服务，把脚本清单拼接为带注释头的 SQL 文件正文。
 * 注释头包含日期、状态、提供人与说明，与页面展示保持一致，便于交付后在其它环境执行。
 *
 * @author laosuye
 */
@Service
public class DbScriptExportService {

    /** 导出文件日期格式。 */
    private static final DateTimeFormatter FILE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /** 单条下载文件名，按业务日期命名。 */
    public String fileName(DbScript script) {
        String date = script.getScriptDate() == null
                ? java.time.LocalDateTime.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                : script.getScriptDate().format(DateTimeFormatter.BASIC_ISO_DATE);
        return "db_script_" + date + ".sql";
    }

    /** 批量下载文件名，始终按时间戳命名，避免与单条下载重名。 */
    public String batchFileName() {
        return "db_scripts_" + java.time.LocalDateTime.now().format(FILE_TIME_FORMAT) + ".sql";
    }

    /** 把脚本列表拼接为 SQL 文件正文，脚本之间空一行分隔。 */
    public byte[] export(List<DbScript> scripts) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < scripts.size(); index++) {
            DbScript script = scripts.get(index);
            if (index > 0) builder.append('\n');
            builder.append("-- 日期: ").append(script.getScriptDate() == null ? "" : script.getScriptDate()).append('\n');
            builder.append("-- 状态: ").append(nullToEmpty(script.getStatus())).append('\n');
            builder.append("-- 提供人: ").append(nullToEmpty(script.getProvider())).append('\n');
            builder.append("-- 说明: ").append(nullToEmpty(script.getDescription())).append('\n');
            String sql = script.getSqlContent() == null ? "" : script.getSqlContent().strip();
            builder.append(sql).append('\n');
        }
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** 空值转空串，避免注释头出现 null。 */
    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
