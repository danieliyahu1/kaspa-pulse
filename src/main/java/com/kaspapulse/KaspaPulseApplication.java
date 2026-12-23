package com.kaspapulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class KaspaPulseApplication {
    public static void main(String[] args) {
        SpringApplication.run(KaspaPulseApplication.class, args);
    }
}
