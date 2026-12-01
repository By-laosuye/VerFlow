package com.laosuye.verflow.modules.delivery.service;

import com.laosuye.verflow.modules.delivery.dto.ApplicationDeliveryConfigRequest;
import com.laosuye.verflow.modules.delivery.dto.ApplicationDeliveryConfigResponse;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 旧版应用交付设置聚合服务，兼容单环境构建规则的原有入口。
 *
 * @author laosuye
 */
@Service
public class ApplicationDeliveryConfigService {

    @Autowired
    private ApplicationSourceConfigService applicationSourceConfigService;

    @Autowired
    private BuildConfigService buildConfigService;

    /** 保存应用代码来源和单条构建配置，任意一项失败时整体回滚。 */
    @Transactional(rollbackFor = Exception.class)
    public ApplicationDeliveryConfigResponse save(Long applicationId, ApplicationDeliveryConfigRequest request) {
        if (!applicationId.equals(request.buildConfig().applicationId())) {
            throw new IllegalArgumentException("构建配置所属应用与当前应用不一致");
        }
        BuildConfigResponse existingConfig = buildConfigService.getByApplicationId(applicationId);
        BuildConfigResponse savedBuildConfig = existingConfig == null
                ? buildConfigService.create(request.buildConfig())
                : buildConfigService.update(existingConfig.id(), request.buildConfig());
        return new ApplicationDeliveryConfigResponse(
                applicationSourceConfigService.save(applicationId, request.sourceConfig()), savedBuildConfig);
    }
}
