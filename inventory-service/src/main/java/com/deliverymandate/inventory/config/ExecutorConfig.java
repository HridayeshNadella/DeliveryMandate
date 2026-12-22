package com.deliverymandate.inventory.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class ExecutorConfig {

    /**
     * Bounded pool for per-line-item stock checks. Bounded queue + CallerRunsPolicy
     * gives backpressure: when saturated, the Kafka listener thread does the work itself
     * and so stops polling faster than we can process.
     */
    @Bean(name = "stockCheckExecutor")
    public ThreadPoolTaskExecutor stockCheckExecutor(
            @Value("${app.stock-check.core-pool-size}") int core,
            @Value("${app.stock-check.max-pool-size}") int max,
            @Value("${app.stock-check.queue-capacity}") int queue) {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(core);
        ex.setMaxPoolSize(max);
        ex.setQueueCapacity(queue);
        ex.setThreadNamePrefix("stock-check-");
        ex.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        return ex;
    }
}
