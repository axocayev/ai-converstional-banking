package com.minibank.customer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class CustomerNumberGenerator {
    private final JdbcTemplate jdbc;
    public CustomerNumberGenerator(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public String next() {
        Long number = jdbc.queryForObject("select nextval('customer_number_seq')", Long.class);
        return "MB%010d".formatted(number);
    }
}
