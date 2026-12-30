package com.sk.boot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * SK-FlowBoot（枢流快速开发平台）应用启动类
 *
 * @author Ray.Hao
 * @since 3.0.0
 */
@EnableAsync
@EnableScheduling
@SpringBootApplication
public class SkFlowBootApplication {

    public static void main(String[] args) {
        SpringApplication.run(SkFlowBootApplication.class, args);
    }

}
