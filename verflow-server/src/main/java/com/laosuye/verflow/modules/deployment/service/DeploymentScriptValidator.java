package com.laosuye.verflow.modules.deployment.service;

import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptValidateResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 启动脚本静态校验服务。
 * 基础检查在这里做，语法层面交给本机的 <code>sh -n</code>：<code>-n</code> 只解析不执行，
 * 脚本内容会先落到临时文件、校验后立刻删除，因此不会产生任何副作用。
 * 运行环境没有 sh（例如开发机为 Windows）时退化为基础检查，并在结果里说明已跳过语法解析。
 *
 * @author laosuye
 */
@Service
public class DeploymentScriptValidator {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeploymentScriptValidator.class);
    /** 与保存校验保持一致的长度上限。 */
    private static final int MAX_LENGTH = 20000;
    /** 语法解析超时，正常脚本毫秒级返回，超时视为异常。 */
    private static final long PARSE_TIMEOUT_SECONDS = 5;
    /** 错误信息回显给页面的最大长度，避免把整段输出塞进弹框。 */
    private static final int MAX_MESSAGE_LENGTH = 400;

    /**
     * 校验脚本内容。
     *
     * @param content 待校验的脚本
     * @return 校验结果，失败时说明具体原因
     */
    public DeploymentScriptValidateResponse validate(String content) {
        String script = normalize(content);
        if (script.isBlank()) {
            return new DeploymentScriptValidateResponse(false, "脚本内容为空，请先生成或编写启动脚本");
        }
        if (script.length() > MAX_LENGTH) {
            return new DeploymentScriptValidateResponse(false,
                    "脚本内容不能超过 " + MAX_LENGTH + " 个字符，当前 " + script.length());
        }
        if (script.indexOf('\u0000') >= 0) {
            return new DeploymentScriptValidateResponse(false, "脚本包含非法控制字符，请重新粘贴");
        }
        Path temporary = null;
        try {
            temporary = Files.createTempFile("verflow-script-", ".sh");
            Files.writeString(temporary, script, StandardCharsets.UTF_8);
            Process process = new ProcessBuilder("sh", "-n", temporary.toString())
                    .redirectErrorStream(true).start();
            boolean finished = process.waitFor(PARSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new DeploymentScriptValidateResponse(false, "脚本语法检查超时，请检查是否包含异常内容");
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.exitValue() == 0) {
                return new DeploymentScriptValidateResponse(true, "脚本语法检查通过");
            }
            return new DeploymentScriptValidateResponse(false, describe(output, temporary));
        } catch (IOException exception) {
            // 本机没有可用的 sh（如 Windows 开发环境），语法解析无法进行，但不影响保存
            LOGGER.warn("跳过脚本语法检查 message={}", exception.getMessage());
            return new DeploymentScriptValidateResponse(true,
                    "基础检查通过（当前环境未提供 sh，已跳过语法解析，实际执行前请在目标主机确认）");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new DeploymentScriptValidateResponse(false, "脚本检查被中断，请重试");
        } finally {
            deleteQuietly(temporary);
        }
    }

    /** 统一换行符并去掉首尾空白，与保存时的归一化保持一致。 */
    private String normalize(String content) {
        if (content == null) return "";
        return content.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    /** 把 sh 的输出整理成页面可读的一行说明，并把临时文件路径换成脚本名。 */
    private String describe(String output, Path temporary) {
        String detail = output == null ? "" : output.trim().replace(temporary.toString(), "start.sh");
        if (detail.isEmpty()) return "脚本语法检查未通过";
        if (detail.length() > MAX_MESSAGE_LENGTH) detail = detail.substring(0, MAX_MESSAGE_LENGTH) + "…";
        return "脚本语法检查未通过：" + detail;
    }

    /** 删除临时文件，失败不影响校验结果。 */
    private void deleteQuietly(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            LOGGER.warn("删除脚本校验临时文件失败 message={}", exception.getMessage());
        }
    }
}
