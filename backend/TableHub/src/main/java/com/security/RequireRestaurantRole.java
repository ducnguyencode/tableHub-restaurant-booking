package com.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// For controllers that have the restaurant id in the path. STAFF means OWNER or STAFF.
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireRestaurantRole {

    MemberRole value() default MemberRole.STAFF;

    String restaurantIdParam() default "restaurantId";
}
