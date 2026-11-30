package com.minibank.foundation;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.server.ResponseStatusException;

@Configuration
public class OwnershipInputConfiguration implements WebMvcConfigurer {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (request.getRequestURI().startsWith("/api/") && (request.getParameterMap().containsKey("customerId")
                        || request.getParameterMap().containsKey("ownerSubject") || request.getParameterMap().containsKey("subject"))) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ownership parameters are not accepted");
                }
                return true;
            }
        });
    }
}
