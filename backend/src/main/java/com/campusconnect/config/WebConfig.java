package com.campusconnect.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.upload.dir:uploads/resumes}")
    private String uploadDir;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Resolve the root uploads directory cleanly without double trailing slashes.
        // Note: direct access to /uploads/** is restricted to ADMIN in SecurityConfig.
        Path resumesPath = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path uploadsRoot = resumesPath.getParent() != null ? resumesPath.getParent() : resumesPath;
        String location = uploadsRoot.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(location);
    }
}
