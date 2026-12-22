package com.deliverymandate.gateway;

import com.deliverymandate.jwt.JwtTokens;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class JwtConfig {

    @Bean
    JwtTokens jwtTokens(@Value("${app.jwt.secret}") String secret, @Value("${app.jwt.issuer}") String issuer) {
        return new JwtTokens(secret, issuer, Duration.ofMinutes(60)); // ttl only matters for issuing; the gateway just verifies
    }
}
