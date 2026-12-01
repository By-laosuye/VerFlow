package com.laosuye.verflow.modules.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.laosuye.verflow.modules.system.entity.SysOperationLog;

/**
 * 操作日志数据访问。单表查询使用 BaseMapper，复杂筛选在 Service 中用条件构造器完成。
 *
 * @author laosuye
 */
public interface SysOperationLogMapper extends BaseMapper<SysOperationLog> {
}
