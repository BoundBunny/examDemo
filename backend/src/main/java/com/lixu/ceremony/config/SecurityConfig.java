package com.lixu.ceremony.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.auth.AuthFilter;
import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.common.ApiExceptionHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    private final AuthFilter authFilter;
    private final ObjectMapper objectMapper;

    public SecurityConfig(AuthFilter authFilter, ObjectMapper objectMapper) {
        this.authFilter = authFilter;
        this.objectMapper = objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(10); }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource(null)))
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers("/api/auth/login", "/api/auth/student/login", "/api/auth/refresh", "/api/auth/logout").permitAll()
                .requestMatchers(request -> {
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    return authentication != null && authentication.getPrincipal() instanceof CurrentUser user && user.display()
                        && request.getRequestURI().startsWith("/api/")
                        && !(request.getMethod().equals("GET") && request.getRequestURI().matches("/api/events/[^/]+/stage/current"));
                }).denyAll()
                .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/auth/change-password").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/student/**").hasRole("STUDENT")
                .requestMatchers(request -> {
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    return authentication != null && authentication.getPrincipal() instanceof CurrentUser user && user.student();
                }).denyAll()
                .requestMatchers("/api/student/**").denyAll()
                .requestMatchers("/api/health", "/actuator/health", "/actuator/info").permitAll()
                .requestMatchers("/ws/**").permitAll()
                // 平台域接口仅平台管理员可访问（租户管理员、员工、学生一律拒绝）
                .requestMatchers("/api/platform/**").hasRole("PLATFORM_ADMIN")
                .requestMatchers("/api/**").authenticated()
                // Everything else is the built Vue SPA (index.html + /assets/**)
                // or a vue-router history path. API routes are protected above.
                .anyRequest().permitAll()
            )
            .exceptionHandling(eh -> eh
                .authenticationEntryPoint((req, res, ex) -> {
                    res.setStatus(401);
                    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    res.setCharacterEncoding("UTF-8");
                    objectMapper.writeValue(res.getWriter(), Map.of("error", Map.of("code", "UNAUTHORIZED", "message", "未登录或登录已过期")));
                })
                .accessDeniedHandler((req, res, ex) -> {
                    res.setStatus(403);
                    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    res.setCharacterEncoding("UTF-8");
                    objectMapper.writeValue(res.getWriter(), Map.of("error", Map.of("code", "FORBIDDEN", "message", "无权访问该资源")));
                })
            )
            .addFilterBefore(authFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(@Value("${lixu.cors.allowed-origins:}") String origins) {
        CorsConfiguration cfg = new CorsConfiguration();
        List<String> list = Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        cfg.setAllowedOrigins(list.isEmpty() ? List.of("http://localhost:5173", "http://127.0.0.1:5173") : list);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setExposedHeaders(List.of("X-Trace-Id", "Content-Disposition"));
        cfg.setAllowCredentials(true);
        cfg.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }
}
