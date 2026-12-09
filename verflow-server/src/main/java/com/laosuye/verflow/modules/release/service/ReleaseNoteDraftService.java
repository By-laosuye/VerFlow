package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.modules.release.dto.ReleaseNoteDraftRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseNoteDraftResponse;
import com.laosuye.verflow.modules.system.service.AiConfig;
import com.laosuye.verflow.modules.system.service.AiConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 发布说明草稿编排服务。
 * 先通过分支上下文服务取提交范围，再按全局开关选择智能生成或规则生成；
 * 提交范围与页面上的「分支最新提交」共用同一次仓库拉取，不重复访问远端仓库。
 * 智能生成失败时回退到规则实现，并在结果中说明原因，保证页面始终有可用草稿。
 *
 * @author laosuye
 */
@Service
public class ReleaseNoteDraftService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseNoteDraftService.class);

    /** 分支上下文服务，提供提交范围。 */
    @Autowired
    private BranchContextService branchContextService;
    /** 规则生成器，始终可用。 */
    @Autowired
    private RuleBasedReleaseNoteGenerator ruleBasedReleaseNoteGenerator;
    /** 智能生成器，可选增强。 */
    @Autowired
    private AiReleaseNoteGenerator aiReleaseNoteGenerator;
    /** 智能配置服务。 */
    @Autowired
    private AiConfigService aiConfigService;

    /**
     * 生成发布说明草稿，只读，不写库。
     *
     * @param request 生成请求
     * @return 三个说明字段与生成来源
     */
    public ReleaseNoteDraftResponse generate(ReleaseNoteDraftRequest request) {
        String branch = request.branchName() == null ? "" : request.branchName().trim();
        BranchInspectResult context = branchContextService.inspect(request.buildConfigId(), branch);
        GitCommitRange range = context.range();
        ReleaseNoteContext noteContext = new ReleaseNoteContext(request.applicationName(),
                request.environmentName(), request.hostCount() == null ? 0 : request.hostCount(), range);
        ReleaseNoteDraft ruleDraft = ruleBasedReleaseNoteGenerator.generate(noteContext);
        ReleaseNoteDraft draft = ruleDraft;
        AiConfig aiConfig = aiConfigService.getConfig();
        String warning = range.warning();
        if (aiConfig.enabled() && range.isEmpty()) {
            // 提交范围为空时没有可分析的内容：模型只会返回空字段（或违反约束编造），
            // 既白等一次推理，又容易被判成失败并给出「智能生成失败」的误导提示，因此直接走规则结果。
            // 页面提示也不追加「已跳过大模型」：范围提示已说明没有新提交，多一句技术说明只是噪音。
            LOGGER.info("提交范围为空，跳过智能生成 buildConfigId={} branch={} baseResolved={}",
                    request.buildConfigId(), branch, range.baseResolved());
        } else if (aiConfig.enabled()) {
            try {
                draft = fillMissing(aiReleaseNoteGenerator.generate(noteContext), ruleDraft);
            } catch (RuntimeException exception) {
                LOGGER.warn("智能生成发布说明失败，已回退规则生成 branch={} commits={}", branch, range.commitCount(),
                        exception);
                warning = appendWarning(warning, "智能生成失败，已改用规则生成");
            }
        }
        // 提交范围非空但正文提不出可读内容（全是合并提交或空说明）时补一句提示，
        // 避免页面只留下一个空白输入框让人不知所措；空范围的提示已由范围 warning 承担。
        if (!range.isEmpty() && isBlank(draft.content())) {
            warning = appendWarning(warning, "未从提交信息中提取到可读内容，请手工补充发布内容");
        }
        LOGGER.info("生成发布说明草稿 buildConfigId={} branch={} source={} commits={} baseResolved={}",
                request.buildConfigId(), branch, draft.source(), range.commitCount(), range.baseResolved());
        return new ReleaseNoteDraftResponse(draft.content(), draft.description(), draft.rollbackDescription(),
                draft.source(), "AI".equals(draft.source()) ? "智能生成" : "规则生成", range.commitCount(),
                range.baseCommitId(), warning);
    }

    /** AI 返回字段缺失时用规则结果补齐，避免页面出现空字段。 */
    private ReleaseNoteDraft fillMissing(ReleaseNoteDraft aiDraft, ReleaseNoteDraft ruleDraft) {
        String content = isBlank(aiDraft.content()) ? ruleDraft.content() : aiDraft.content();
        String description = isBlank(aiDraft.description()) ? ruleDraft.description() : aiDraft.description();
        String rollback = isBlank(aiDraft.rollbackDescription()) ? ruleDraft.rollbackDescription()
                : aiDraft.rollbackDescription();
        return new ReleaseNoteDraft(content, description, rollback, aiDraft.source());
    }

    /** 合并退化提示与降级提示，保留全部信息。 */
    private String appendWarning(String warning, String extra) {
        if (isBlank(warning)) return extra;
        return warning + "；" + extra;
    }

    /** 判断字符串是否为空白。 */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
