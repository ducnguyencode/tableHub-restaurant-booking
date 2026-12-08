package com.controllers.admin;

import com.dto.admin.ApproveRestaurantRequest;
import com.services.admin.AdminService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @PostMapping("/restaurants/{id}/approval")
    public ResponseEntity<String> approveRestaurant(
            @PathVariable Long id,
            @RequestBody ApproveRestaurantRequest request) {
        
        adminService.processRestaurantApproval(id, request);
        return ResponseEntity.ok("Restaurant status updated successfully to: " + request.getAction());
    }
}