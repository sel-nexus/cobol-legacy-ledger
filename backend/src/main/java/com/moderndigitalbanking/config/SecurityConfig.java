package com.moderndigitalbanking.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moderndigitalbanking.auth.AuthService;
import com.moderndigitalbanking.shared.ApiExceptionHandler.ErrorResponse;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/** Configure stateless bearer-only authentication and exact public routes. */
@Configuration
public class SecurityConfig {
    /** Hash customer credentials with BCrypt at a bounded work factor. */
    @Bean public PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }
    /** Supply UTC time so expiry logic can use a deterministic clock in tests. */
    @Bean public Clock clock() { return Clock.systemUTC(); }
    /** Apply auth, explicit CORS and safe response headers without cookie sessions. */
    @Bean public SecurityFilterChain securityFilterChain(HttpSecurity http, AuthService service,
            ObjectMapper mapper, @Value("${app.cors-origins}") String origins) throws Exception {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
        cors.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setAllowCredentials(false);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        http.cors(c -> c.configurationSource(source))
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable())
                .formLogin(c -> c.disable()).httpBasic(c -> c.disable()).logout(c -> c.disable())
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint((request, response, ex) -> {
                    response.setStatus(401);
                    response.setContentType("application/json");
                    mapper.writeValue(response.getOutputStream(), new ErrorResponse("UNAUTHORIZED", "Sign in to continue.", Map.of()));
                }))
                .addFilterBefore(new SessionFilter(service, mapper), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
