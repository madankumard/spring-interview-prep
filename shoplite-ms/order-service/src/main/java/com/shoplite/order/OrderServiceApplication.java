package com.shoplite.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

@SpringBootApplication
public class OrderServiceApplication {

    public static void main(String[] args) {
        // run in UTC everywhere: timestamps are stored as UTC, and PostgreSQL 18 rejects
        // legacy JVM zone names such as Asia/Calcutta that the JDBC driver would send at connect time
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
