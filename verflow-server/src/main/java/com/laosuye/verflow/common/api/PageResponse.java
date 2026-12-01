package com.laosuye.verflow.common.api;

import java.util.List;

/**
 * 分页接口统一响应数据，避免各业务模块重复定义分页字段。
 *
 * @param records 当前页数据
 * @param total 总记录数
 * @param pageNo 当前页码
 * @param pageSize 每页数量
 * @param <T> 数据类型
 * @author laosuye
 */
public record PageResponse<T>(List<T> records, long total, long pageNo, long pageSize) {
}
