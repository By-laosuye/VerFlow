package com.laosuye.verflow.modules.deployment.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 发布配置的受控类型化参数实体，敏感参数仅允许使用加密字段保存。
 *
 * @author laosuye
 */
@Data
@TableName("deployment_config_variable")
public class DeploymentConfigVariable extends BaseModel {

    /** 所属发布配置主键。 */
    @TableField("deployment_config_id")
    private Long deploymentConfigId;
    /** 受控参数键。 */
    @TableField("variable_key")
    private String variableKey;
    /** 参数类型。 */
    @TableField("value_type")
    private String valueType;
    /** 非敏感参数值。 */
    @TableField("plain_value")
    private String plainValue;
    /** 敏感参数加密值，不向接口返回。 */
    @TableField("encrypted_value")
    private String encryptedValue;
    /** 敏感参数加密向量，不向接口返回。 */
    @TableField("value_iv")
    private String valueIv;
    /** 参数展示顺序。 */
    @TableField("sort_order")
    private Integer sortOrder;
    /** 参数说明。 */
    @TableField("remark")
    private String remark;
}
