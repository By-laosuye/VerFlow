package com.laosuye.verflow.config;

import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 定时任务调度配置。调度线程池与业务执行线程池隔离,避免大发布占满线程导致扫描停滞。
 * V1 单实例部署,不引入分布式调度框架。
 *
 * @author laosuye
 */
@Configuration
@EnableScheduling
public class SchedulerConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(SchedulerConfig.class);

    /** 派发到期任务的专用线程池,只做领取后的路由与投递。 */
    @Bean("scheduledTaskExecutor")
    public ThreadPoolTaskExecutor scheduledTaskExecutor(
            @Value("${verflow.scheduler.core-pool-size:1}") int corePoolSize,
            @Value("${verflow.scheduler.max-pool-size:2}") int maxPoolSize,
            @Value("${verflow.scheduler.queue-capacity:100}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("verflow-schedule-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.setRejectedExecutionHandler((task, threadPoolExecutor) -> {
            LOGGER.warn("定时任务线程池已满,改由调用线程执行 activeCount={} queueSize={}",
                    threadPoolExecutor.getActiveCount(), threadPoolExecutor.getQueue().size());
            new ThreadPoolExecutor.CallerRunsPolicy().rejectedExecution(task, threadPoolExecutor);
        });
        executor.initialize();
        return executor;
    }
}
