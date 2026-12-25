package com.nithingodugu.tomatolive;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@SpringBootApplication
@EnableScheduling
@Controller
@OpenAPIDefinition(info = @Info(title = "Tomato Live", version = "1.0",
        description = "Create test actors first. Paste one token into Authorize to try that role."))
@SecurityScheme(name = "jwt", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class TomatoLiveApplication {
    public static void main(String[] args) {
        SpringApplication.run(TomatoLiveApplication.class, args);
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/docs";
    }

    @GetMapping("/health")
    @org.springframework.web.bind.annotation.ResponseBody
    public String health() {
        return "ok";
    }
}
