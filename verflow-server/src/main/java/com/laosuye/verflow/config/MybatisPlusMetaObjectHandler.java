package com.laosuye.verflow.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

/**
 * MyBatis-Plus 审计字段自动填充处理器。
 * 新增时填充创建/更新信息和逻辑删除初始值；修改时仅更新更新人和更新时间。
 *
 * @author laosuye
 */
@Component
public class MybatisPlusMetaObjectHandler implements MetaObjectHandler {

    /** 当前操作用户提供者。 */
    @Resource
    private CurrentUserProvider currentUserProvider;

    /**
     * 插入实体前自动填充公共基类字段。
     *
     * @param metaObject MyBatis 元对象
     */
    @Override
    public void insertFill(MetaObject metaObject) {
        Long userId = currentUserProvider.getCurrentUserId();
        LocalDateTime now = LocalDateTime.now();
        strictInsertFill(metaObject, "createTime", LocalDateTime.class, now);
        strictInsertFill(metaObject, "createUserId", Long.class, userId);
        strictInsertFill(metaObject, "updateTime", LocalDateTime.class, now);
        strictInsertFill(metaObject, "updateUserId", Long.class, userId);
        strictInsertFill(metaObject, "deleteFlag", Integer.class, 0);
    }

    /**
     * 更新实体前自动填充最后修改信息。
     *
     * @param metaObject MyBatis 元对象
     */
    @Override
    public void updateFill(MetaObject metaObject) {
        Long userId = currentUserProvider.getCurrentUserId();
        strictUpdateFill(metaObject, "updateTime", LocalDateTime.class, LocalDateTime.now());
        strictUpdateFill(metaObject, "updateUserId", Long.class, userId);
    }
}
