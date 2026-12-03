package com.security;

import com.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

public class RestaurantRoleInterceptor implements HandlerInterceptor {

    private final RestaurantSecurityGuard guard;

    public RestaurantRoleInterceptor(RestaurantSecurityGuard guard) {
        this.guard = guard;
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequireRestaurantRole rule = method.getMethodAnnotation(RequireRestaurantRole.class);
        if (rule == null) {
            rule = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequireRestaurantRole.class);
        }
        if (rule == null) {
            return true;
        }

        Map<String, String> pathVariables =
            (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String raw = pathVariables == null ? null : pathVariables.get(rule.restaurantIdParam());
        if (raw == null) {
            throw new IllegalStateException("Path variable '" + rule.restaurantIdParam()
                + "' required by @RequireRestaurantRole not found on " + method);
        }

        Long restaurantId;
        try {
            restaurantId = Long.valueOf(raw);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("INVALID_RESTAURANT_ID", "Invalid restaurant id");
        }
        guard.require(restaurantId, rule.value());
        return true;
    }
}
