package com.laosuye.verflow.modules.release.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 发布申请目标主机快照实体,保存申请时的主机范围,后续执行只读取快照。
 * 快照仅包含非敏感连接信息,绝不保存密码或私钥明文。
 *
 * @author laosuye
 */
@Data
@TableName("release_application_host")
public class ReleaseApplicationHost extends BaseModel {

    /** 所属发布申请主键。 */
    @TableField("release_application_id")
    private Long releaseApplicationId;
    /** 原始主机主键,仅用于追溯。 */
    @TableField("host_id")
    private Long hostId;
    /** 主机名称快照。 */
    @TableField("host_name")
    private String hostName;
    /** 主机地址快照,用于历史展示。 */
    @TableField("host_address")
    private String hostAddress;
    /** SSH 端口快照,用于历史展示。 */
    @TableField("ssh_port")
    private Integer sshPort;
    /** 非敏感连接与发布范围快照,不保存密码和私钥明文。 */
    @TableField("host_snapshot_json")
    private String hostSnapshotJson;
    /** 主机顺序,后续执行时按该顺序调度。 */
    @TableField("sort_order")
    private Integer sortOrder;
    /** 主机发布状态。 */
    @TableField("status")
    private String status;
    /** 当前或最后执行的主机步骤编码。 */
    @TableField("current_step")
    private String currentStep;
    /** 主机实际开始执行时间。 */
    @TableField("start_time")
    private LocalDateTime startTime;
    /** 主机实际结束执行时间。 */
    @TableField("end_time")
    private LocalDateTime endTime;
    /** 主机执行耗时,单位秒。 */
    @TableField("duration_seconds")
    private Integer durationSeconds;
    /** 主机失败或超时的脱敏摘要。 */
    @TableField("failure_reason")
    private String failureReason;
    /** 相对目标主机受控部署根目录的备份路径。 */
    @TableField("backup_path")
    private String backupPath;
}
