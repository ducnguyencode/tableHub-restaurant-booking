package com.services.catalog;

import java.security.Principal;
import java.util.List;

import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.User;
import com.repositories.RestaurantRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CatalogAccess {
    private final EntityManager database;
    private final RestaurantRepository restaurants;

    public CatalogAccess(EntityManager database, RestaurantRepository restaurants) {
        this.database = database;
        this.restaurants = restaurants;
    }

    User user(Principal principal) {
        if (principal == null || principal.getName() == null) throw unauthorized();
        String subject = principal.getName();
        User user;
        if (subject.matches("[0-9]{1,19}")) {
            try {
                user = database.find(User.class, Long.valueOf(subject));
            } catch (NumberFormatException ignored) {
                throw unauthorized();
            }
        } else {
            user = database.createQuery("select u from User u where u.email = :email", User.class)
                .setParameter("email", subject).setMaxResults(1).getSingleResultOrNull();
        }
        if (user == null || !"ACTIVE".equals(user.getStatus())) throw unauthorized();
        return user;
    }

    Restaurant accessible(Principal principal, long restaurantId, boolean ownerOnly, boolean write) {
        User actor = user(principal);
        Restaurant restaurant = write
            ? database.find(Restaurant.class, restaurantId, LockModeType.PESSIMISTIC_WRITE)
            : database.find(Restaurant.class, restaurantId);
        if (restaurant == null) throw CatalogRules.missing();
        List<String> roles = ownerOnly ? List.of("OWNER") : List.of("OWNER", "STAFF");
        boolean allowed = !database.createQuery("""
            select m from RestaurantMember m where m.restaurant.id = :restaurant
            and m.user.id = :user and m.status = 'ACTIVE' and m.memberRole in :roles
            """, RestaurantMember.class).setParameter("restaurant", restaurantId)
            .setParameter("user", actor.getId()).setParameter("roles", roles)
            .setMaxResults(1).getResultList().isEmpty();
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to manage this restaurant.");
        return restaurant;
    }

    Restaurant published(long id) {
        return restaurants.findByIdAndStatus(id, "ACTIVE").orElseThrow(CatalogRules::missing);
    }

    private ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in.");
    }
}
