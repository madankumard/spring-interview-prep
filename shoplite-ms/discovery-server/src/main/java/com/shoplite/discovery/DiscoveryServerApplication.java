package com.shoplite.discovery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer;

import java.util.TimeZone;

@SpringBootApplication
@EnableEurekaServer
public class DiscoveryServerApplication {

    public static void main(String[] args) {
        // UTC like the other services: log timestamps line up across all consoles
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(DiscoveryServerApplication.class, args);
    }
}
