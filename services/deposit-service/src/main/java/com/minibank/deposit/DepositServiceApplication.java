package com.minibank.deposit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.minibank.deposit", "com.minibank.foundation"})
public class DepositServiceApplication {
    public static void main(String[] args) { SpringApplication.run(DepositServiceApplication.class, args); }
}
