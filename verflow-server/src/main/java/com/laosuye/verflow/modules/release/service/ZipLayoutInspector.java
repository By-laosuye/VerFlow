package com.laosuye.verflow.modules.release.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ZIP 发布包顶层目录检查器。
 * 用户手工压缩整个文件夹时,包内所有文件会共享同一个顶层目录;
 * 平台以资源目录作为落点时,这个顶层目录会与资源目录叠加,导致多出一层同名目录。
 * 本工具只读 ZIP 条目名做判断,不解压、不重写发布包,也不影响包完整性校验。
 *
 * @author laosuye
 */
public final class ZipLayoutInspector {

    private static final Logger LOGGER = LoggerFactory.getLogger(ZipLayoutInspector.class);

    /** 允许的顶层目录名字符,避免目录名进入远端命令时引入 Shell 特殊字符。 */
    private static final Pattern SAFE_DIRECTORY_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*$");
    /** 需要忽略的压缩包元数据目录前缀。 */
    private static final Set<String> IGNORED_DIRECTORY_PREFIXES = Set.of("__MACOSX/");
    /** 需要忽略的压缩包元数据文件名。 */
    private static final Set<String> IGNORED_FILE_NAMES = Set.of(".DS_Store", "Thumbs.db", "desktop.ini");

    private ZipLayoutInspector() {
    }

    /**
     * 判断发布包是否由"压缩整个文件夹"产生,返回需要剥掉的顶层目录名。
     * 只有所有有效文件都位于同一个安全顶层目录时才返回结果,其余情况一律返回空字符串,
     * 平铺包和包含多个顶层目录的包不返回目录名,保持原有发布行为。
     *
     * @param zipFile 受控本地发布包路径
     * @return 唯一顶层目录名;无需剥层或结构异常时返回空字符串
     */
    public static String inspect(Path zipFile) {
        if (zipFile == null || !Files.isRegularFile(zipFile)) return "";
        Set<String> topSegments = new HashSet<>();
        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                // 目录条目不参与判断,只统计实际文件
                if (entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/');
                while (name.startsWith("./")) name = name.substring(2);
                // 忽略操作系统生成的元数据文件,避免干扰顶层目录判断
                String fileName = name.substring(name.lastIndexOf('/') + 1);
                if (IGNORED_FILE_NAMES.contains(fileName)) continue;
                if (isIgnoredDirectory(name)) continue;
                int slash = name.indexOf('/');
                // 根目录下直接放文件、目录名不安全或出现多个顶层目录时,不做剥层
                if (slash <= 0) return "";
                String segment = name.substring(0, slash);
                if (!SAFE_DIRECTORY_NAME.matcher(segment).matches()) return "";
                topSegments.add(segment);
                if (topSegments.size() > 1) return "";
            }
        } catch (IOException exception) {
            // 读取失败不阻断发布,回退为整包替换的原有行为
            LOGGER.warn("读取 ZIP 发布包条目失败，跳过顶层目录检查：{}", zipFile, exception);
            return "";
        }
        return topSegments.size() == 1 ? topSegments.iterator().next() : "";
    }

    /** 判断条目是否位于需要忽略的元数据目录下。 */
    private static boolean isIgnoredDirectory(String name) {
        for (String prefix : IGNORED_DIRECTORY_PREFIXES) {
            if (name.startsWith(prefix)) return true;
        }
        return false;
    }
}
