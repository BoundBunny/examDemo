package com.lixu.ceremony.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = request.getHeader("X-Trace-Id");
        if (traceId == null || traceId.isBlank() || traceId.length() > 64) {
            traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        }
        MDC.put("traceId", traceId);
        response.setHeader("X-Trace-Id", traceId);
        // SPA 入口 (index.html / 任意 history 路由) 绝不缓存：发布新构建后浏览器总拿到最新
        // index.html，进而引用最新 hash 的 JS/CSS，避免旧资源残留导致的“登录后卡住”。
        String uri = request.getRequestURI();
        boolean isSpaEntry = "GET".equalsIgnoreCase(request.getMethod())
                && !uri.startsWith("/api/")
                && !uri.startsWith("/ws/")
                && !uri.startsWith("/actuator/")
                && !uri.contains(".");
        if ("GET".equalsIgnoreCase(request.getMethod())
                && (isSpaEntry || uri.equals("/") || uri.equals("/index.html"))) {
            response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0");
            response.setHeader("Pragma", "no-cache");
            response.setDateHeader("Expires", 0);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove("traceId");
        }
    }
}
