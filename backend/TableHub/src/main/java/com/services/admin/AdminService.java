package com.services.admin;

import com.dto.admin.ApproveRestaurantRequest;
import com.entities.Restaurant;
import com.repositories.RestaurantRepository;
import com.repositories.operations.DiningTableRepository;
import com.repositories.operations.OpeningHourRepository;
import com.repositories.operations.RestaurantMemberRepository;
import java.util.Date;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminService {
    private static final String PENDING = "PENDING_APPROVAL";

    private final RestaurantRepository restaurantRepository;
    private final RestaurantMemberRepository members;
    private final OpeningHourRepository shifts;
    private final DiningTableRepository tables;

    public AdminService(RestaurantRepository restaurantRepository, RestaurantMemberRepository members,
            OpeningHourRepository shifts, DiningTableRepository tables) {
        this.restaurantRepository = restaurantRepository;
        this.members = members;
        this.shifts = shifts;
        this.tables = tables;
    }

    public record ApprovalRequirements(boolean activeOwner, boolean openingHours, boolean activeTable) {}
    public record PendingRestaurant(long id, String name, String address, String district, String city,
        ApprovalRequirements requirements) {}

    @Transactional(readOnly = true)
    public Page<PendingRestaurant> pendingRestaurants(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination settings.");
        }
        return restaurantRepository.findByStatusOrderByCreatedAtAscIdAsc(PENDING, PageRequest.of(page, size))
            .map(r -> new PendingRestaurant(r.getId(), r.getName(), r.getAddress(), r.getDistrict(), r.getCity(),
                approvalRequirements(r.getId())));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void processRestaurantApproval(Long restaurantId, ApproveRestaurantRequest request) {
        String action = request.getAction() == null ? "" : request.getAction().strip().toUpperCase(Locale.ROOT);
        if (!"APPROVE".equals(action) && !"REJECT".equals(action)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose APPROVE or REJECT.");
        }
        String reason = request.getReason() == null ? "" : request.getReason().strip();
        if ("REJECT".equals(action) && (reason.isEmpty() || reason.length() > 500)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a rejection reason of up to 500 characters.");
        }
        Restaurant restaurant = restaurantRepository.findForUpdate(restaurantId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Restaurant not found."));
        if (!PENDING.equals(restaurant.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending restaurants can be reviewed.");
        }
        if ("APPROVE".equals(action)) {
            var requirements = approvalRequirements(restaurantId);
            if (!requirements.activeOwner() || !requirements.openingHours() || !requirements.activeTable()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Approval requires an active owner, at least one opening shift, and at least one active table.");
            }
            restaurant.setStatus("ACTIVE");
            restaurant.setStatusReason(null);
        } else {
            restaurant.setStatus("REJECTED");
            restaurant.setStatusReason(reason);
        }
        restaurant.setUpdatedAt(new Date());
    }

    private ApprovalRequirements approvalRequirements(long restaurantId) {
        return new ApprovalRequirements(
            members.existsByRestaurantIdAndMemberRoleAndStatusAndUserStatus(restaurantId, "OWNER", "ACTIVE", "ACTIVE"),
            shifts.hasValidOpeningShift(restaurantId),
            tables.countByRestaurantIdAndIsActiveTrue(restaurantId) > 0);
    }
}
