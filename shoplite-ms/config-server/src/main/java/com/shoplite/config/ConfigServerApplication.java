package com.shoplite.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.config.server.EnableConfigServer;

import java.util.TimeZone;

@SpringBootApplication
@EnableConfigServer
public class ConfigServerApplication {

    public static void main(String[] args) {
        // UTC like the other services: log timestamps line up across all consoles
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(ConfigServerApplication.class, args);
    }
}
