
package com.nexabank;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class NexaBankApplication {

    public static void main(String[] args) {

        SpringApplication.run(
            NexaBankApplication.class, args
        );

        System.out.println("================================");
        System.out.println(" NEXA BANK SERVER STARTED");
        System.out.println(" http://localhost:8080");
        System.out.println("================================");

    }
}
