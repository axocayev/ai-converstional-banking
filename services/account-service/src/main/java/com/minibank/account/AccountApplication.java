package com.minibank.account;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.minibank.account", "com.minibank.foundation"})
public class AccountApplication {
    public static void main(String[] args) { SpringApplication.run(AccountApplication.class, args); }
}
