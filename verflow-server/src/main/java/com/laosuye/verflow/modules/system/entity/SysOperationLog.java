package com.laosuye.verflow.modules.system.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 操作日志实体。记录谁在什么时间对哪个对象做了什么动作，日志落库后不再修改或删除。
 *
 * @author laosuye
 */
@TableName("sys_operation_log")
@Data
public class SysOperationLog extends BaseModel {

    /** 操作发生时间。 */
    @TableField("operation_time")
    private LocalDateTime operationTime;

    /** 操作人用户主键，0 表示系统自动动作。 */
    @TableField("operator_user_id")
    private Long operatorUserId;

    /** 操作人显示名快照，用户改名或删除后仍可追溯。 */
    @TableField("operator_name")
    private String operatorName;

    /** 业务模块。 */
    @TableField("module")
    private String module;

    /** 动作类型，保存 OperationType 枚举名。 */
    @TableField("operation_type")
    private String operationType;

    /** 动作描述。 */
    @TableField("operation_desc")
    private String operationDesc;

    /** 目标对象类型。 */
    @TableField("target_type")
    private String targetType;

    /** 目标主键，批量操作为逗号分隔的 ID 串。 */
    @TableField("target_id")
    private String targetId;

    /** 目标名称快照。 */
    @TableField("target_name")
    private String targetName;

    /** 脱敏后的操作摘要。 */
    @TableField("detail")
    private String detail;

    /** 接口路径。 */
    @TableField("request_uri")
    private String requestUri;

    /** HTTP 方法；系统动作为 SYSTEM。 */
    @TableField("request_method")
    private String requestMethod;

    /** 来源 IP。 */
    @TableField("ip")
    private String ip;

    /** 与访问日志关联的追踪标识。 */
    @TableField("trace_id")
    private String traceId;

    /** 操作结果：SUCCESS / FAIL。 */
    @TableField("status")
    private String status;

    /** 失败原因，已脱敏。 */
    @TableField("error_message")
    private String errorMessage;

    /** 业务方法耗时，单位毫秒。 */
    @TableField("duration_ms")
    private Long durationMs;
}
