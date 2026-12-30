package com.atoms.builder;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.atoms")
@EnableScheduling
public class BuilderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(BuilderServiceApplication.class, args);
    }
}
