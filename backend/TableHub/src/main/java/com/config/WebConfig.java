package com.config;

import com.security.RestaurantRoleInterceptor;
import com.security.RestaurantSecurityGuard;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final RestaurantSecurityGuard guard;

    public WebConfig(RestaurantSecurityGuard guard) {
        this.guard = guard;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RestaurantRoleInterceptor(guard)).addPathPatterns("/api/v1/**");
    }
}
