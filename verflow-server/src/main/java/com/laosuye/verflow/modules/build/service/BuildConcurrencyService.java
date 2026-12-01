package com.laosuye.verflow.modules.build.service;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** 基于 Redis 的应用级构建互斥锁和取消标记服务。 @author laosuye */
@Service
public class BuildConcurrencyService {
    private static final Duration LOCK_TTL = Duration.ofHours(4);
    @Autowired private StringRedisTemplate stringRedisTemplate;
    public boolean acquire(Long applicationId, String taskNo) { return Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(lockKey(applicationId), taskNo, LOCK_TTL)); }
    public void release(Long applicationId, String taskNo) { if (taskNo.equals(stringRedisTemplate.opsForValue().get(lockKey(applicationId)))) stringRedisTemplate.delete(lockKey(applicationId)); }
    public void requestCancel(String taskNo) { stringRedisTemplate.opsForValue().set(cancelKey(taskNo), "1", Duration.ofHours(24)); }
    public boolean isCancelRequested(String taskNo) { return Boolean.TRUE.equals(stringRedisTemplate.hasKey(cancelKey(taskNo))); }
    public void clearCancel(String taskNo) { stringRedisTemplate.delete(cancelKey(taskNo)); }
    private String lockKey(Long applicationId) { return "verflow:build:lock:" + applicationId; }
    private String cancelKey(String taskNo) { return "verflow:build:cancel:" + taskNo; }
}
