package com.example.bfhl;

import com.example.bfhl.service.BfhlClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BfhlQualifierApplication {

    public static void main(String[] args) {
        SpringApplication.run(BfhlQualifierApplication.class, args)
                         .getBean(BfhlClient.class)
                         .run(); // trigger flow on startup (no controller)
    }
}
