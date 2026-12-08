package com.controllers.admin;

import com.dto.admin.ApproveRestaurantRequest;
import com.services.admin.AdminService;
import com.services.admin.AdminService.PendingRestaurant;
import java.util.List;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    public record ApprovalPage(List<PendingRestaurant> content, int number, int totalPages, long totalElements) {}

    @GetMapping("/restaurants")
    public ApprovalPage pendingRestaurants(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var pending = adminService.pendingRestaurants(page, size);
        return new ApprovalPage(pending.getContent(), pending.getNumber(), pending.getTotalPages(), pending.getTotalElements());
    }

    @PostMapping("/restaurants/{id}/approval")
    public ResponseEntity<String> approveRestaurant(
            @PathVariable Long id,
            @RequestBody ApproveRestaurantRequest request) {
        adminService.processRestaurantApproval(id, request);
        return ResponseEntity.ok("Restaurant status updated successfully to: " + request.getAction());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail approvalError(ResponseStatusException error) {
        return error.getBody();
    }
}
