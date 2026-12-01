package com.laosuye.verflow.common.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 业务实体公共基类，统一维护主键、创建/更新审计字段及逻辑删除标记。
 *
 * @author laosuye
 */
@Data
public class BaseModel {

    /** 数据库自增主键。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 数据创建时间，由 MyBatis-Plus 插入填充。 */
    @TableField(value = "create_time", fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 创建人用户主键，由 MyBatis-Plus 插入填充。 */
    @TableField(value = "create_user_id", fill = FieldFill.INSERT)
    private Long createUserId;

    /** 数据最后更新时间，由 MyBatis-Plus 插入和更新填充。 */
    @TableField(value = "update_time", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    /** 最后更新人用户主键，由 MyBatis-Plus 插入和更新填充。 */
    @TableField(value = "update_user_id", fill = FieldFill.INSERT_UPDATE)
    private Long updateUserId;

    /** 逻辑删除标记：0-未删除，1-已删除。 */
    @TableLogic(value = "0", delval = "1")
    @TableField(value = "delete_flag", fill = FieldFill.INSERT)
    private Integer deleteFlag;
}
