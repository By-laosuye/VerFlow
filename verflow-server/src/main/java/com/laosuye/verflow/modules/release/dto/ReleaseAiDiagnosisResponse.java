package com.laosuye.verflow.modules.release.dto;

import java.util.List;

/**
 * 发布失败智能诊断结果。
 * 诊断只读日志与执行快照，不写库、不触发任何发布动作。
 *
 * @param summary 最可能原因
 * @param actions 排查建议
 * @param source 结果来源，固定为 AI
 * @author laosuye
 */
public record ReleaseAiDiagnosisResponse(String summary, List<String> actions, String source) {
}
