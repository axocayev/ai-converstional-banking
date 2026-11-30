package com.minibank.transfer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.minibank.transfer", "com.minibank.foundation"})
public class TransferApplication {
    public static void main(String[] args) { SpringApplication.run(TransferApplication.class, args); }
}
