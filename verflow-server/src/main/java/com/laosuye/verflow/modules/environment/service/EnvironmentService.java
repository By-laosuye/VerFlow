package com.laosuye.verflow.modules.environment.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.environment.dto.EnvironmentRequest;
import com.laosuye.verflow.modules.environment.dto.EnvironmentResponse;
import com.laosuye.verflow.modules.environment.entity.Environment;
import com.laosuye.verflow.modules.environment.mapper.EnvironmentMapper;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 部署环境管理服务，负责环境基础配置的维护和环境编码唯一性校验。
 *
 * @author laosuye
 */
@Service
public class EnvironmentService {

    private static final Logger LOGGER = LoggerFactory.getLogger(EnvironmentService.class);

    /** 环境数据访问对象。 */
    @Resource
    private EnvironmentMapper environmentMapper;

    /** 按环境编码或名称分页查询环境。 */
    public PageResponse<EnvironmentResponse> page(String keyword, long pageNo, long pageSize) {
        Page<Environment> page = new Page<>(pageNo, pageSize);
        String normalizedKeyword = normalizeOptionalText(keyword);
        IPage<Environment> result = environmentMapper.selectPage(page, Wrappers.<Environment>lambdaQuery()
                .and(normalizedKeyword != null, wrapper -> wrapper
                        .like(Environment::getEnvironmentCode, normalizedKeyword)
                        .or()
                        .like(Environment::getEnvironmentName, normalizedKeyword))
                .orderByAsc(Environment::getEnvironmentCode));
        return new PageResponse<>(result.getRecords().stream().map(this::toResponse).toList(),
                result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 新增环境。 */
    @Transactional(rollbackFor = Exception.class)
    public EnvironmentResponse create(EnvironmentRequest request) {
        String environmentCode = request.environmentCode().trim();
        ensureEnvironmentCodeAvailable(environmentCode, null);
        Environment environment = new Environment();
        applyRequest(environment, request, true);
        environmentMapper.insert(environment);
        LOGGER.info("新增环境 environmentId={} environmentCode={}", environment.getId(), environment.getEnvironmentCode());
        return toResponse(environment);
    }

    /** 修改环境；环境编码一旦创建不得变更，避免破坏后续配置引用。 */
    @Transactional(rollbackFor = Exception.class)
    public EnvironmentResponse update(Long id, EnvironmentRequest request) {
        Environment environment = getRequiredEnvironment(id);
        if (!environment.getEnvironmentCode().equals(request.environmentCode().trim())) {
            throw new IllegalArgumentException("环境编码创建后不允许修改");
        }
        applyRequest(environment, request, false);
        environmentMapper.updateById(environment);
        LOGGER.info("修改环境 environmentId={} environmentCode={}", environment.getId(), environment.getEnvironmentCode());
        return toResponse(environment);
    }

    /** 逻辑删除环境。后续应用和发布模块接入后将在此增加引用校验。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Environment environment = getRequiredEnvironment(id);
        environmentMapper.deleteById(id);
        LOGGER.info("删除环境 environmentId={} environmentCode={}", environment.getId(), environment.getEnvironmentCode());
    }

    /** 获取存在且未逻辑删除的环境，供后续应用和发布模块复用。 */
    public Environment getRequiredEnvironment(Long id) {
        Environment environment = environmentMapper.selectById(id);
        if (environment == null) {
            throw new IllegalArgumentException("环境不存在或已删除");
        }
        return environment;
    }

    /** 将请求字段写入实体；修改时保留不可变的环境编码。 */
    private void applyRequest(Environment environment, EnvironmentRequest request, boolean creating) {
        if (creating) {
            environment.setEnvironmentCode(request.environmentCode().trim());
        }
        environment.setEnvironmentName(request.environmentName().trim());
        environment.setSpringProfile(normalizeOptionalText(request.springProfile()));
        environment.setStatus(request.status());
        environment.setDescription(normalizeOptionalText(request.description()));
    }

    /** 校验逻辑未删除范围内的环境编码唯一。 */
    private void ensureEnvironmentCodeAvailable(String environmentCode, Long excludedId) {
        Long count = environmentMapper.selectCount(Wrappers.<Environment>lambdaQuery()
                .eq(Environment::getEnvironmentCode, environmentCode)
                .ne(excludedId != null, Environment::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("环境编码已存在");
        }
    }

    /** 转换为接口返回数据。 */
    private EnvironmentResponse toResponse(Environment environment) {
        return new EnvironmentResponse(
                environment.getId(), environment.getEnvironmentCode(), environment.getEnvironmentName(),
                environment.getSpringProfile(), environment.getStatus(), environment.getDescription());
    }

    /** 规范可为空的文本字段。 */
    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
