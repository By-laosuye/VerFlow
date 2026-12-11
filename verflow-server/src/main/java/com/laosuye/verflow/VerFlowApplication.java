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
// 只扫描各业务模块下 mapper 子包中的接口。不能放宽到 com.laosuye.verflow.modules，
// 否则业务接口（如 NotifyChannel）会被 MyBatis 注册成 Mapper 代理，
// 按接口类型注入时会拿到代理对象，调用任意方法即抛 BindingException。
@MapperScan("com.laosuye.verflow.modules.**.mapper")
@SpringBootApplication
public class VerFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(VerFlowApplication.class, args);
    }
}
