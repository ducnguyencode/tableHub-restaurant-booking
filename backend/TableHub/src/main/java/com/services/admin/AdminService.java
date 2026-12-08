package com.services.admin;

import com.dto.admin.ApproveRestaurantRequest;
import com.entities.Restaurant;
import com.repositories.RestaurantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {

    private final RestaurantRepository restaurantRepository;

    public AdminService(RestaurantRepository restaurantRepository) {
        this.restaurantRepository = restaurantRepository;
    }

    @Transactional
    public void processRestaurantApproval(Long restaurantId, ApproveRestaurantRequest request) {
        Restaurant restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new RuntimeException("Restaurant not found with id: " + restaurantId));

        if ("APPROVE".equalsIgnoreCase(request.getAction())) {
            restaurant.setStatus("ACTIVE");
            restaurant.setStatusReason(null);
        } else if ("REJECT".equalsIgnoreCase(request.getAction())) {
            restaurant.setStatus("REJECTED");
            restaurant.setStatusReason(request.getReason());
        } else {
            throw new RuntimeException("Invalid action. Must be APPROVE or REJECT");
        }
        
        restaurantRepository.save(restaurant);
    }
}