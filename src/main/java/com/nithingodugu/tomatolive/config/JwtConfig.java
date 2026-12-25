package com.nithingodugu.tomatolive.config;

import com.nithingodugu.tomatolive.dto.Actor;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@Configuration
public class JwtConfig implements WebMvcConfigurer, HandlerInterceptor {
    private final SecretKey key;
    private final JwtParser parser;

    public JwtConfig(@Value("${tomato.jwt}") String secret) {
        key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        parser = Jwts.parser().verifyWith(key).requireIssuer("tomato").build();
    }

    public String token(String id, String role) {
        return Jwts.builder().issuer("tomato").subject(id).claim("role", role)
                .expiration(new Date(System.currentTimeMillis() + 86400000))
                .signWith(key, Jwts.SIG.HS256).compact();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**")
                .excludePathPatterns("/api/eval/actors", "/api/payments/webhook");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            try {
                Claims claims = parser.parseSignedClaims(auth.substring(7)).getPayload();
                if (claims.getExpiration() != null && claims.getSubject() != null) {
                    request.setAttribute("actor", new Actor(claims.getSubject(), claims.get("role", String.class)));
                    return true;
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                // Expired and invalid tokens get the same response.
            }
        }
        throw new ResponseStatusException(UNAUTHORIZED, "Valid bearer token required");
    }
}
