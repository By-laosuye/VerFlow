package com.laosuye.verflow.modules.system.dto;

import java.util.List;

/**
 * 本机 JDK 扫描结果。
 *
 * @param platform 平台标识：WINDOWS、LINUX 或 MACOS，前端据此提示路径格式
 * @param options 扫描到且校验通过的 JDK 列表，按主版本升序排列
 * @author laosuye
 */
public record JavaHomeScanResponse(String platform, List<JavaHomeOptionResponse> options) {
}
