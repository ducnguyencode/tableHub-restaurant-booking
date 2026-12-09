package com.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Entity
@Table(
        name = "reservation_table",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_res_table_pair",
                    columnNames = {"reservation_id", "table_id"}
            )
        }
)
public class ReservationTable {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "restaurant_id", nullable = false)
    private Long restaurantId;

    // Hibernate 7 requires every column in one @JoinColumns to share insertable/updatable.
    // restaurant_id is written by the field above, so the associations stay read-only
    // and reservation_id / table_id are written by their own columns.
    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "table_id", nullable = false)
    private Long tableId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(
                name = "restaurant_id",
                referencedColumnName = "restaurant_id",
                insertable = false,
                updatable = false
        ),
        @JoinColumn(
                name = "reservation_id",
                referencedColumnName = "id",
                nullable = false,
                insertable = false,
                updatable = false
        )
    })
    private Reservation reservation;

    // Cross-tenant composite FK (restaurant_id, table_id) is enforced at the database level in V1.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(
                name = "restaurant_id",
                referencedColumnName = "restaurant_id",
                insertable = false,
                updatable = false
        ),
        @JoinColumn(
                name = "table_id",
                referencedColumnName = "id",
                nullable = false,
                insertable = false,
                updatable = false
        )
    })
    private DiningTable diningTable;

    // Nullable when assigned automatically by the system.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by")
    private User assignedBy;

    @Column(name = "assigned_at", nullable = false, updatable = false)
    private LocalDateTime assignedAt;

    public ReservationTable() {
    }

    @PrePersist
    protected void onCreate() {
        if (this.assignedAt == null) {
            this.assignedAt = LocalDateTime.now(VN_ZONE);
        }
        if (this.reservation != null) {
            if (this.reservationId == null) {
                this.reservationId = this.reservation.getId();
            }
            if (this.restaurantId == null) {
                this.restaurantId = this.reservation.getRestaurantId();
            }
        }
        if (this.tableId == null && this.diningTable != null) {
            this.tableId = this.diningTable.getId();
        }
        if (this.restaurantId == null && this.diningTable != null && this.diningTable.getRestaurant() != null) {
            this.restaurantId = this.diningTable.getRestaurant().getId();
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRestaurantId() {
        return restaurantId;
    }

    public void setRestaurantId(Long restaurantId) {
        this.restaurantId = restaurantId;
    }

    public Reservation getReservation() {
        return reservation;
    }

    public void setReservation(Reservation reservation) {
        this.reservation = reservation;
        if (reservation != null) {
            if (reservation.getId() != null) {
                this.reservationId = reservation.getId();
            }
            if (reservation.getRestaurantId() != null) {
                this.restaurantId = reservation.getRestaurantId();
            }
        }
    }

    public DiningTable getDiningTable() {
        return diningTable;
    }

    public void setDiningTable(DiningTable diningTable) {
        this.diningTable = diningTable;
        if (diningTable != null && diningTable.getId() != null) {
            this.tableId = diningTable.getId();
        }
    }

    public User getAssignedBy() {
        return assignedBy;
    }

    public void setAssignedBy(User assignedBy) {
        this.assignedBy = assignedBy;
    }

    public LocalDateTime getAssignedAt() {
        return assignedAt;
    }

    public void setAssignedAt(LocalDateTime assignedAt) {
        this.assignedAt = assignedAt;
    }
}