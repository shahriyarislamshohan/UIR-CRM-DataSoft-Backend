package com.datasoft.uir;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class UirApplication {

    public static void main(String[] args) {
        SpringApplication.run(UirApplication.class, args);
    }
}
