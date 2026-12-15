package com.services.operations;

import com.dto.operations.TableDtos.*;
import com.entities.DiningTable;
import com.entities.Restaurant;
import com.repositories.operations.DiningTableRepository;
import com.services.operations.port.OperationsException;
import com.services.booking.port.RealtimeBoardEventPort;
import com.services.operations.port.ReservationImpactPort;
import com.services.operations.port.RestaurantAccessPort;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DiningTableService {

    private final DiningTableRepository tableRepository;
    private final EntityManager entityManager;
    private final RestaurantAccessPort accessPort;
    private final ReservationImpactPort reservationImpactPort;
    private final RealtimeBoardEventPort boardEvents;

    public DiningTableService(
        DiningTableRepository tableRepository,
        EntityManager entityManager,
        RestaurantAccessPort accessPort,
        ReservationImpactPort reservationImpactPort,
        RealtimeBoardEventPort boardEvents
    ) {
        this.boardEvents = boardEvents;
        this.tableRepository = tableRepository;
        this.entityManager = entityManager;
        this.accessPort = accessPort;
        this.reservationImpactPort = reservationImpactPort;
    }

    @Transactional(readOnly = true)
    public List<TableResponse> listTables(Long restaurantId) {
        requireStaffOrOwner(restaurantId);
        return tableRepository.findByRestaurantIdOrderByAreaNameAscTableCodeAsc(restaurantId)
            .stream()
            .map(TableResponse::from)
            .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TableResponse createTable(Long restaurantId, CreateTableRequest req) {
        requireOwner(restaurantId);
        accessPort.lockRestaurantForUpdate(restaurantId);

        int minParty = req.minPartySize() != null ? req.minPartySize() : 1;
        if (minParty > req.capacity()) {
            throw new OperationsException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARTY_RANGE",
                "Minimum party size cannot exceed table capacity"
            );
        }

        String normalizedCode = req.tableCode().trim().toUpperCase();
        if (tableRepository.existsByRestaurantIdAndTableCodeIgnoreCase(restaurantId, normalizedCode)) {
            throw new OperationsException(
                HttpStatus.CONFLICT,
                "DUPLICATE_TABLE_CODE",
                "Table code " + normalizedCode + " already exists in this restaurant"
            );
        }

        DiningTable table = new DiningTable();
        table.setRestaurant(entityManager.getReference(Restaurant.class, restaurantId));
        table.setAreaName(req.areaName().trim());
        table.setTableCode(normalizedCode);
        table.setMinPartySize(minParty);
        table.setCapacity(req.capacity());
        table.setIsCombinable(Boolean.TRUE.equals(req.isCombinable()));
        table.setPosX(req.posX() != null ? req.posX() : 0);
        table.setPosY(req.posY() != null ? req.posY() : 0);
        table.setIsActive(true);

        TableResponse created = TableResponse.from(tableRepository.save(table));
        boardEvents.publishBoardUpdated(restaurantId, "TABLE_CREATED", null);
        return created;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TableResponse updateTable(Long restaurantId, Long tableId, UpdateTableRequest req) {
        requireOwner(restaurantId);
        accessPort.lockRestaurantForUpdate(restaurantId);

        if (req.minPartySize() > req.capacity()) {
            throw new OperationsException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARTY_RANGE",
                "Minimum party size cannot exceed table capacity"
            );
        }

        DiningTable table = tableRepository.findByIdAndRestaurantIdForUpdate(tableId, restaurantId)
            .orElseThrow(() -> new OperationsException(HttpStatus.NOT_FOUND, "TABLE_NOT_FOUND", "Table not found"));

        String normalizedCode = req.tableCode().trim().toUpperCase();
        if (!table.getTableCode().equalsIgnoreCase(normalizedCode)
            && tableRepository.existsByRestaurantIdAndTableCodeIgnoreCase(restaurantId, normalizedCode)) {
            throw new OperationsException(
                HttpStatus.CONFLICT,
                "DUPLICATE_TABLE_CODE",
                "Table code " + normalizedCode + " already exists in this restaurant"
            );
        }

        boolean willDisable = table.isIsActive() && Boolean.FALSE.equals(req.isActive());
        boolean capacityReduced = req.capacity() < table.getCapacity();

        // Guardrail E27: Prevent disabling table or reducing capacity when occupied or impacting future bookings
        if (willDisable || capacityReduced) {
            if (reservationImpactPort.hasActiveCheckedInOnTable(restaurantId, tableId)) {
                throw new OperationsException(
                    HttpStatus.CONFLICT,
                    "TABLE_CURRENTLY_OCCUPIED",
                    "Table currently has a CHECKED_IN reservation and cannot be disabled or resized"
                );
            }
            long conflicting = reservationImpactPort.countFutureConfirmedConflictingTable(
                restaurantId, tableId, req.capacity(), willDisable
            );
            if (conflicting > 0) {
                throw new OperationsException(
                    HttpStatus.CONFLICT,
                    "TABLE_HAS_FUTURE_RESERVATIONS",
                    conflicting + " upcoming confirmed reservation(s) are affected. Please reassign tables before saving."
                );
            }
        }

        // Guardrail E20: Prevent disabling the last active table while restaurant is ACTIVE
        if (willDisable && accessPort.isRestaurantActive(restaurantId)) {
            long activeCount = tableRepository.countByRestaurantIdAndIsActiveTrue(restaurantId);
            if (activeCount <= 1) {
                throw new OperationsException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "LAST_ACTIVE_TABLE",
                    "An ACTIVE restaurant must retain at least one active dining table"
                );
            }
        }

        table.setAreaName(req.areaName().trim());
        table.setTableCode(normalizedCode);
        table.setMinPartySize(req.minPartySize());
        table.setCapacity(req.capacity());
        table.setIsCombinable(req.isCombinable());
        if (req.posX() != null) table.setPosX(req.posX());
        if (req.posY() != null) table.setPosY(req.posY());
        table.setIsActive(req.isActive());

        TableResponse updated = TableResponse.from(tableRepository.save(table));
        boardEvents.publishBoardUpdated(restaurantId, "TABLE_UPDATED", null);
        return updated;
    }

    private void requireOwner(Long restaurantId) {
        if (!accessPort.isUserOwner(restaurantId, accessPort.getCurrentUserId())) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only restaurant OWNER can perform this action");
        }
    }

    private void requireStaffOrOwner(Long restaurantId) {
        if (!accessPort.isUserStaffOrOwner(restaurantId, accessPort.getCurrentUserId())) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not a member of this restaurant");
        }
    }
}
