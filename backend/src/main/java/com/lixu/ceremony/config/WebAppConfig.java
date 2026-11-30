package com.lixu.ceremony.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Serve the built Vue SPA from the Spring Boot port so the whole system can be
 * reached on a single URL (default http://127.0.0.1:8080).
 *
 * During development the Vite dev server on :5173 can still be used for HMR.
 * For a production-like run: cd frontend && npm run build, then start the jar.
 */
@Configuration
public class WebAppConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WebAppConfig.class);

    @Value("${lixu.web.dist:../frontend/dist}")
    private String frontendDist;

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        // The resource resolver can serve index.html for sub-paths, but the
        // exact root ("/") needs an explicit forward.
        registry.addViewController("/").setViewName("forward:/index.html");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path root = Paths.get(frontendDist).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            log.warn("Frontend dist directory not found: {}; SPA will not be served from the backend", root);
            return;
        }

        String location = root.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }

        registry.addResourceHandler("/**")
            .addResourceLocations(location)
            .resourceChain(true)
            .addResolver(new PathResourceResolver() {
                @Override
                protected Resource getResource(String resourcePath, Resource location) throws IOException {
                    if (resourcePath == null || resourcePath.isEmpty()) {
                        return location.createRelative("index.html");
                    }
                    // Never turn unknown API / websocket / actuator paths into index.html.
                    if (resourcePath.startsWith("api/")
                        || resourcePath.startsWith("ws/")
                        || resourcePath.startsWith("actuator/")) {
                        return null;
                    }

                    Resource requested = location.createRelative(resourcePath);
                    if (requested.exists() && requested.isReadable()) {
                        return requested;
                    }

                    // A missing file with an extension should stay a 404; a vue-router
                    // history path (for example /login or /events/<id>/participants)
                    // falls back to index.html.
                    if (resourcePath.contains(".")) {
                        return null;
                    }
                    return location.createRelative("index.html");
                }
            });

        log.info("Serving Vue SPA from {} on the Spring Boot port", root);
    }
}
