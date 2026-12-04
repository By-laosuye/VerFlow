package com.laosuye.verflow.modules.deployment.dto;

/**
 * 脚本预览结果，保存前用于确认最终写入目标主机的内容。
 * 每个应用只生成一个脚本，语义固定为先停止旧进程再启动新进程，不接受命令行参数。
 *
 * @param flavor 脚本形态
 * @param scriptContent 渲染后的 start.sh 内容
 * @author laosuye
 */
public record DeploymentScriptPreviewResponse(String flavor, String scriptContent) { }
