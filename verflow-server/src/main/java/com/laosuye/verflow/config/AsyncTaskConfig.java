package com.laosuye.verflow.config;

import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 构建、发布与回滚共用的内置任务线程池配置。
 * V1 不引入独立 Worker，线程池参数由部署环境配置提供。
 *
 * @author laosuye
 */
@Configuration
public class AsyncTaskConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(AsyncTaskConfig.class);

    @Bean("verflowTaskExecutor")
    public ThreadPoolTaskExecutor verflowTaskExecutor(
            @Value("${verflow.task.core-pool-size:2}") int corePoolSize,
            @Value("${verflow.task.max-pool-size:4}") int maxPoolSize,
            @Value("${verflow.task.queue-capacity:50}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("verflow-task-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.setRejectedExecutionHandler((task, threadPoolExecutor) -> {
            LOGGER.warn("异步任务线程池已满，改由调用线程执行 activeCount={} poolSize={} queueSize={}",
                    threadPoolExecutor.getActiveCount(),
                    threadPoolExecutor.getPoolSize(),
                    threadPoolExecutor.getQueue().size());
            new ThreadPoolExecutor.CallerRunsPolicy().rejectedExecution(task, threadPoolExecutor);
        });
        executor.initialize();
        return executor;
    }
}
