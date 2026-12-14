package com.devterse.terselog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class TerselogApplication {

    public static void main(String[] args) {
        SpringApplication.run(TerselogApplication.class, args);
    }

}
