package com.laosuye.verflow.common.support;

import java.util.regex.Pattern;

/**
 * 日志文本清洗工具。
 * 构建、打包与远端命令的输出常带 ANSI 控制序列(颜色、光标移动、清屏),
 * 直接落盘会在页面显示成 [32m、[0m 之类的乱码;
 * 进度条还会用回车符原地刷新,不处理会让整段输出挤在同一行。
 * 这里统一剥离控制序列并把回车归一为换行,保证日志可直接阅读与下载。
 *
 * @author laosuye
 */
public final class LogTextSanitizer {

    /** CSI 序列:ESC [ 参数 终结符,覆盖颜色、光标与擦除指令。 */
    private static final Pattern CSI_SEQUENCE = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    /** OSC 序列:ESC ] ... BEL/ST 结束,覆盖窗口标题与终端超链接。 */
    private static final Pattern OSC_SEQUENCE = Pattern.compile("\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)");
    /** 其余双字节转义序列,例如 ESC(B 字符集切换。 */
    private static final Pattern OTHER_ESCAPE = Pattern.compile("\u001B[@-_]");

    private LogTextSanitizer() {
    }

    /**
     * 清洗一段日志文本,空值原样返回。
     *
     * @param text 原始文本
     * @return 去除控制序列并归一换行后的文本
     */
    public static String sanitize(String text) {
        if (text == null || text.isEmpty()) return text;
        String cleaned = CSI_SEQUENCE.matcher(text).replaceAll("");
        cleaned = OSC_SEQUENCE.matcher(cleaned).replaceAll("");
        cleaned = OTHER_ESCAPE.matcher(cleaned).replaceAll("");
        // 进度条用回车原地刷新,统一换成换行,避免整段输出粘在同一行
        if (cleaned.indexOf('\r') >= 0) cleaned = cleaned.replace("\r\n", "\n").replace('\r', '\n');
        return cleaned;
    }
}
