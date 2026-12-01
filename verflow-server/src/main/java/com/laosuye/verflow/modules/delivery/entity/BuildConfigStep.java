package com.laosuye.verflow.modules.delivery.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 构建配置中的单个受控步骤实体。
 *
 * @author laosuye
 */
@Data
@TableName("build_config_step")
public class BuildConfigStep extends BaseModel {

    /** 所属构建配置主键。 */
    @TableField("build_config_id")
    private Long buildConfigId;

    /** 步骤顺序。 */
    @TableField("step_order")
    private Integer stepOrder;

    /** 用户可读步骤名称。 */
    @TableField("step_name")
    private String stepName;

    /** 受控构建操作类型。 */
    @TableField("operation_type")
    private String operationType;

    /** JSON 字符串数组形式的安全工具参数。 */
    @TableField("arguments_json")
    private String argumentsJson;

    /** 相对 Git 工作目录的执行目录。 */
    @TableField("working_directory")
    private String workingDirectory;

    /** 可选单步骤超时秒数。 */
    @TableField("timeout_seconds")
    private Integer timeoutSeconds;

    /** 步骤备注。 */
    @TableField("remark")
    private String remark;
}
