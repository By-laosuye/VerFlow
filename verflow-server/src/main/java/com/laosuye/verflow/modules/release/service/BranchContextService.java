package com.laosuye.verflow.modules.release.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigResponse;
import com.laosuye.verflow.modules.delivery.service.BuildConfigService;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.enums.PackageSourceType;
import com.laosuye.verflow.modules.release.enums.ReleaseStatus;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationMapper;
import com.laosuye.verflow.modules.system.service.GlobalConfigService;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 分支上下文查询服务。
 *
 * 在线打包页面有两条入口需要仓库信息：确认发布内容的「分支最新提交」和生成发布说明的「提交范围」。
 * 两者都从这里取值，走同一次受控仓库拉取（{@link GitCommitInspectService#inspectBranch}），
 * 短时间内对同一构建配置与分支的重复查询会复用缓存，不再为两份数据各拉一遍历史。
 *
 * @author laosuye
 */
@Service
public class BranchContextService {

    /** 构建配置业务服务，用于取得仓库地址与凭证。 */
    @Autowired
    private BuildConfigService buildConfigService;
    /** 发布申请数据访问对象，用于定位上一次成功发布的提交。 */
    @Resource
    private ReleaseApplicationMapper releaseApplicationMapper;
    /** 受控 Git 查询服务。 */
    @Autowired
    private GitCommitInspectService gitCommitInspectService;
    /** 全局配置服务，提供发布说明的提交条数上限。 */
    @Autowired
    private GlobalConfigService globalConfigService;

    /**
     * 查询分支上下文：最新提交与自上次成功发布以来的提交范围。
     *
     * @param buildConfigId 构建配置主键
     * @param branchName 分支名称
     * @return 一次拉取得到的最新提交与提交范围
     */
    public BranchInspectResult inspect(Long buildConfigId, String branchName) {
        BuildConfigResponse buildConfig = requireEnabledBuildConfig(buildConfigId);
        String branch = branchName == null ? "" : branchName.trim();
        if (branch.isEmpty()) {
            throw new IllegalArgumentException("请选择在线打包使用的分支");
        }
        String baseCommitId = findBaseCommitId(buildConfig.id(), branch);
        return gitCommitInspectService.inspectBranch(buildConfig.id(), buildConfig.repositoryUrl(),
                buildConfig.gitCredentialId(), branch, baseCommitId, globalConfigService.getNoteMaxCommits());
    }

    /**
     * 查询上一次成功发布的提交作为比较基点。
     * 只认在线打包来源，因为其他来源没有可比较的提交号；找不到时返回 null 由调用方退化为最近若干条。
     */
    private String findBaseCommitId(Long buildConfigId, String branchName) {
        ReleaseApplication base = releaseApplicationMapper.selectOne(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getBuildConfigId, buildConfigId)
                .eq(ReleaseApplication::getBranchName, branchName)
                .eq(ReleaseApplication::getPackageSourceType, PackageSourceType.ONLINE_BUILD.getCode())
                .eq(ReleaseApplication::getStatus, ReleaseStatus.SUCCESS.getValue())
                .isNotNull(ReleaseApplication::getCommitId)
                .ne(ReleaseApplication::getCommitId, "")
                .orderByDesc(ReleaseApplication::getCreateTime)
                .orderByDesc(ReleaseApplication::getId)
                .last("LIMIT 1"));
        return base == null ? null : base.getCommitId();
    }

    /** 校验构建配置存在且启用，避免读取已停用配置的仓库与凭证。 */
    private BuildConfigResponse requireEnabledBuildConfig(Long buildConfigId) {
        if (buildConfigId == null) throw new IllegalArgumentException("请选择在线打包使用的构建配置");
        BuildConfigResponse buildConfig = buildConfigService.get(buildConfigId);
        if (!Integer.valueOf(1).equals(buildConfig.status())) {
            throw new IllegalArgumentException("构建配置已停用，请选择启用状态的构建配置");
        }
        return buildConfig;
    }
}
