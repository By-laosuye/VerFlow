package com.laosuye.verflow.modules.system.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 全局系统配置实体，以配置键和值承载可扩展的非敏感平台参数。
 *
 * @author laosuye
 */
@Data
@TableName("system_config")
public class SystemConfig extends BaseModel {

    /** 配置键，全局唯一，例如 BUILD_WORKSPACE_ROOT。 */
    @TableField("config_key")
    private String configKey;

    /** 配置值。敏感信息不得存入该字段，应使用专用加密配置。 */
    @TableField("config_value")
    private String configValue;

    /** 配置说明，便于后续管理页面扩展时展示。 */
    @TableField("description")
    private String description;
}
