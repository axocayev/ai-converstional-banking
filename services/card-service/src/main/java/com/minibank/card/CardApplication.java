package com.minibank.card;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.minibank.card", "com.minibank.foundation"})
public class CardApplication {
    public static void main(String[] args) { SpringApplication.run(CardApplication.class, args); }
}
