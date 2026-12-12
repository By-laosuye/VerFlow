package com.laosuye.verflow.modules.scheduler.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;

/**
 * 定时任务数据访问接口,单表 CRUD 复用 MyBatis-Plus BaseMapper。
 *
 * @author laosuye
 */
public interface ScheduledTaskMapper extends BaseMapper<ScheduledTask> {
}
