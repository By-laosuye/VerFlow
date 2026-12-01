package com.laosuye.verflow.modules.build.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/** 打包成功后归档的受控制品实体。 @author laosuye */
@Data
@TableName("build_artifact")
public class BuildArtifact extends BaseModel {
    /** 所属打包任务主键。 */
    @TableField("build_task_id") private Long buildTaskId;
    /** 所属应用主键。 */
    @TableField("application_id") private Long applicationId;
    /** 制品下载文件名。 */
    @TableField("artifact_name") private String artifactName;
    /** 制品类型：ZIP、JAR、WAR。 */
    @TableField("artifact_type") private String artifactType;
    /** 相对构建根目录的物理路径。 */
    @TableField("storage_path") private String storagePath;
    /** 制品字节大小。 */
    @TableField("file_size") private Long fileSize;
    /** SHA-256 完整性校验值。 */
    @TableField("sha256") private String sha256;
    /** 制品可用状态。 */
    @TableField("status") private String status;
}
