package com.laosuye.verflow.modules.host.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 目标主机分组实体，用于页面左侧分类与后续环境绑定。
 *
 * @author laosuye
 */
@Data
@TableName("host_group")
public class HostGroup extends BaseModel {

    /** 主机分组名称。 */
    @TableField("group_name")
    private String groupName;

    /** 主机分组说明。 */
    @TableField("description")
    private String description;

    /** 是否系统默认分组：1-是，0-否。 */
    @TableField("is_default")
    private Integer isDefault;
}
