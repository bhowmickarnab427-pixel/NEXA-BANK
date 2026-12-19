
package com.nexabank.controller;

import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    private final JdbcTemplate jdbcTemplate;

    public HealthController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/api/status")
    public Map<String, String> checkStatus() {

        jdbcTemplate.queryForObject(
            "SELECT 1", Integer.class
        );

        return Map.of(
            "application", "NEXA BANK",
            "backend", "Connected",
            "database", "Connected",
            "status", "Running"
        );
    }
}
