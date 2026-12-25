package com.nithingodugu.tomatolive.config;

import com.nithingodugu.tomatolive.dto.Actor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;

@Configuration
public class RateLimit implements WebMvcConfigurer, HandlerInterceptor {
    private final Map<String, Integer> hits = new HashMap<>();
    private long minute;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).order(10).addPathPatterns("/api/**")
                .excludePathPatterns("/api/payments/webhook");
    }

    @Override
    public synchronized boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getDispatcherType() != jakarta.servlet.DispatcherType.REQUEST) return true;
        long now = System.currentTimeMillis() / 60000;
        if (minute != now) {
            hits.clear();
            minute = now;
        }
        Actor actor = (Actor) request.getAttribute("actor");
        boolean support = request.getRequestURI().equals("/api/support/ask");
        String key = actor == null ? request.getRemoteAddr() : actor.id() + ":" + support;
        int limit = actor == null ? 30 : support ? 60 : 1800;
        if (hits.merge(key, 1, Integer::sum) > limit) {
            response.setHeader("Retry-After", String.valueOf(60 - System.currentTimeMillis() / 1000 % 60));
            throw new ResponseStatusException(TOO_MANY_REQUESTS, "Try again next minute");
        }
        return true;
    }
}
