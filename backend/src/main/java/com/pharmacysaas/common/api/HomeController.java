package com.pharmacysaas.common.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HomeController {
    @GetMapping("/")
    public Map<String, String> home() {
        return Map.of(
                "status", "ok",
                "service", "pharmacy-api",
                "frontend", "http://localhost:5173",
                "apiDocs", "http://localhost:8080/swagger-ui.html"
        );
    }
}
