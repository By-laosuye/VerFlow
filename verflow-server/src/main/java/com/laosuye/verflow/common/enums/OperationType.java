package com.laosuye.verflow.common.enums;

/**
 * 操作日志动作类型。日志表以字符串保存枚举名，便于筛选与扩展。
 *
 * @author laosuye
 */
public enum OperationType {

    /** 新建对象。 */
    CREATE,
    /** 修改对象。 */
    UPDATE,
    /** 删除对象。 */
    DELETE,
    /** 发起执行类动作。 */
    EXECUTE,
    /** 取消动作。 */
    CANCEL,
    /** 回滚动作。 */
    ROLLBACK,
    /** 状态变更。 */
    STATUS,
    /** 重置状态。 */
    RESET,
    /** 标记同步。 */
    SYNC,
    /** 文件上传。 */
    UPLOAD,
    /** 登录。 */
    LOGIN,
    /** 登出。 */
    LOGOUT,
    /** 系统自动动作。 */
    SYSTEM
}
