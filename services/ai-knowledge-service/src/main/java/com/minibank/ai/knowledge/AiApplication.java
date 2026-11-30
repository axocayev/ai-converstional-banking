package com.minibank.ai.knowledge;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication(scanBasePackages="com.minibank.ai.knowledge")
@org.springframework.context.annotation.Import({com.minibank.foundation.SecurityConfiguration.class,com.minibank.foundation.CorrelationFilter.class,com.minibank.foundation.ApiExceptionHandler.class,com.minibank.foundation.OwnershipInputConfiguration.class})
public class AiApplication { public static void main(String[] args){SpringApplication.run(AiApplication.class,args);} }
