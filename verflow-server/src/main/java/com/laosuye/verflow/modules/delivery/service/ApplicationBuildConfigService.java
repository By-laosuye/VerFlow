package com.laosuye.verflow.modules.delivery.service;

import com.laosuye.verflow.modules.delivery.dto.ApplicationBuildConfigSaveRequest;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 应用代码来源与环境打包配置聚合服务，保证两类配置同步保存。
 *
 * @author laosuye
 */
@Service
public class ApplicationBuildConfigService {

    @Autowired
    private ApplicationSourceConfigService applicationSourceConfigService;

    @Autowired
    private BuildConfigService buildConfigService;

    /** 新增环境打包配置并同步保存其所属应用的代码来源。 */
    @Transactional(rollbackFor = Exception.class)
    public BuildConfigResponse create(ApplicationBuildConfigSaveRequest request) {
        Long applicationId = request.buildConfig().applicationId();
        applicationSourceConfigService.save(applicationId, request.sourceConfig());
        return buildConfigService.create(request.buildConfig());
    }

    /** 修改环境打包配置并同步保存其所属应用的代码来源。 */
    @Transactional(rollbackFor = Exception.class)
    public BuildConfigResponse update(Long buildConfigId, ApplicationBuildConfigSaveRequest request) {
        Long applicationId = request.buildConfig().applicationId();
        applicationSourceConfigService.save(applicationId, request.sourceConfig());
        return buildConfigService.update(buildConfigId, request.buildConfig());
    }
}
