package com.config;

import com.common.ApiException;
import com.security.AuthenticatedUser;
import com.security.RestaurantRoleInterceptor;
import com.security.RestaurantSecurityGuard;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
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

    // Lets controllers take an AuthenticatedUser parameter whichever login flow issued the token.
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return AuthenticatedUser.class.equals(parameter.getParameterType());
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mav,
                                          NativeWebRequest request, WebDataBinderFactory binders) {
                AuthenticatedUser user = RestaurantSecurityGuard.currentUser();
                if (user == null) {
                    throw ApiException.unauthorized("UNAUTHORIZED", "Authentication is required");
                }
                return user;
            }
        });
    }
}
