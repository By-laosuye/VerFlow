package com.laosuye.verflow.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.system.entity.SystemConfig;
import com.laosuye.verflow.modules.system.mapper.SystemConfigMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * 全局配置键值存储，供构建运行配置、AI 生成配置等场景共用。
 * 只承载非敏感的键值读写；敏感信息必须由调用方加密后再写入。
 *
 * @author laosuye
 */
@Component
public class SystemConfigStore {

    /** 全局系统配置数据访问对象。 */
    @Resource
    private SystemConfigMapper systemConfigMapper;

    /**
     * 按配置键查询未逻辑删除的全局配置。
     *
     * @param configKey 配置键
     * @return 配置记录，不存在时返回 null
     */
    public SystemConfig findByKey(String configKey) {
        return systemConfigMapper.selectOne(Wrappers.<SystemConfig>lambdaQuery()
                .eq(SystemConfig::getConfigKey, configKey));
    }

    /**
     * 写入或更新配置项；值为空且记录不存在时不落库，保持配置表干净。
     *
     * @param configKey 配置键
     * @param configValue 配置值，null 按空串保存
     * @param description 配置说明
     */
    public void save(String configKey, String configValue, String description) {
        SystemConfig config = findByKey(configKey);
        if (config == null && configValue == null) return;
        String storedValue = configValue == null ? "" : configValue;
        if (config == null) {
            config = new SystemConfig();
            config.setConfigKey(configKey);
            config.setConfigValue(storedValue);
            config.setDescription(description);
            systemConfigMapper.insert(config);
            return;
        }
        config.setConfigValue(storedValue);
        config.setDescription(description);
        systemConfigMapper.updateById(config);
    }
}
