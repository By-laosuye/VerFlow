package com.laosuye.verflow;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * VerFlow 后端启动类。
 *
 * @author laosuye
 */
@EnableAsync
@MapperScan("com.laosuye.verflow.modules")
@SpringBootApplication
public class VerFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(VerFlowApplication.class, args);
    }
}
