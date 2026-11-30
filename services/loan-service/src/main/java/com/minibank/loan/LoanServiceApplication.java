package com.minibank.loan;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication(scanBasePackages={"com.minibank.loan","com.minibank.foundation"})
public class LoanServiceApplication { public static void main(String[] args) { SpringApplication.run(LoanServiceApplication.class,args); } }
