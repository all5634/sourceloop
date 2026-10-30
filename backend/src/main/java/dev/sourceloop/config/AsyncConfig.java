package dev.sourceloop.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AsyncConfig {

    /**
     * 问答请求用虚拟线程跑：调用模型是纯阻塞 IO，虚拟线程比线程池更合适，
     * 也不会把 Tomcat 的工作线程占住。
     */
    @Bean(destroyMethod = "close")
    public ExecutorService chatExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
