package com.example.supportbot.max;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.example.supportbot")
@EnableJpaRepositories(basePackages = "com.example.supportbot.repository")
@EntityScan(basePackages = "com.example.supportbot")
@EnableScheduling
public class MaxBotApplication {

    public static void main(String[] args) {
        SpringApplication.run(MaxBotApplication.class, args);
    }
}
