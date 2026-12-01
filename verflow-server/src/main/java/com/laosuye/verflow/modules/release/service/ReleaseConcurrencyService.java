package com.laosuye.verflow.modules.release.service;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 基于 Redis 的发布互斥与取消标记服务。
 * 锁粒度为“应用 + 环境”,保证同一应用同一环境同一时间只有一次发布在执行,
 * 避免不同申请同时替换同一批主机上的文件或互相停止服务;取消标记按执行编号隔离。
 *
 * @author laosuye
 */
@Service
public class ReleaseConcurrencyService {

    /** 发布锁过期时长,覆盖单次发布整体时限,进程异常退出后由启动恢复任务兜底。 */
    private static final Duration LOCK_TTL = Duration.ofHours(4);
    /** 取消标记保留时长,保证执行线程在任一步骤前都能读到取消请求。 */
    private static final Duration CANCEL_TTL = Duration.ofHours(24);

    /** Redis 字符串客户端,用于发布锁与取消标记。 */
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 尝试获取应用-环境发布锁。
     *
     * @param applicationId 应用主键
     * @param environmentId 环境主键
     * @param executionNo 本次执行编号,作为锁的持有者标识
     * @return 获取成功返回 true,已被其他执行持有时返回 false
     */
    public boolean acquire(Long applicationId, Long environmentId, String executionNo) {
        return Boolean.TRUE.equals(stringRedisTemplate.opsForValue()
                .setIfAbsent(lockKey(applicationId, environmentId), executionNo, LOCK_TTL));
    }

    /**
     * 释放发布锁,仅当锁仍由本次执行持有时删除,避免误删其他执行的锁。
     *
     * @param applicationId 应用主键
     * @param environmentId 环境主键
     * @param executionNo 本次执行编号
     */
    public void release(Long applicationId, Long environmentId, String executionNo) {
        if (executionNo == null) return;
        String key = lockKey(applicationId, environmentId);
        if (executionNo.equals(stringRedisTemplate.opsForValue().get(key))) {
            stringRedisTemplate.delete(key);
        }
    }

    /**
     * 写入取消标记,执行线程在下一个检查点读取。
     *
     * @param executionNo 本次执行编号
     */
    public void requestCancel(String executionNo) {
        if (executionNo == null || executionNo.isBlank()) return;
        stringRedisTemplate.opsForValue().set(cancelKey(executionNo), "1", CANCEL_TTL);
    }

    /**
     * 判断是否已请求取消。
     *
     * @param executionNo 本次执行编号
     * @return 已请求取消返回 true
     */
    public boolean isCancelRequested(String executionNo) {
        return executionNo != null && !executionNo.isBlank()
                && Boolean.TRUE.equals(stringRedisTemplate.hasKey(cancelKey(executionNo)));
    }

    /**
     * 清理取消标记,在执行线程结束时调用,避免标记长期占用内存。
     *
     * @param executionNo 本次执行编号
     */
    public void clearCancel(String executionNo) {
        if (executionNo == null || executionNo.isBlank()) return;
        stringRedisTemplate.delete(cancelKey(executionNo));
    }

    /** 组装应用-环境发布锁键。 */
    private String lockKey(Long applicationId, Long environmentId) {
        return "verflow:release:lock:" + applicationId + ":" + environmentId;
    }

    /** 组装发布取消标记键。 */
    private String cancelKey(String executionNo) {
        return "verflow:release:cancel:" + executionNo;
    }
}
