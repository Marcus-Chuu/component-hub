package com.company.componenthub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * description : 企业组件资产中心后端服务启动入口
 */
@SpringBootApplication
@EnableScheduling
public class ComponentHubApplication {
    /**
     * description : 启动 Spring Boot 应用
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(ComponentHubApplication.class, args);
    }
}
