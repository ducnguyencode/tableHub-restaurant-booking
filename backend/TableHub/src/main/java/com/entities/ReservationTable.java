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

@Entity
@Table(
        name = "reservation_table",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uq_res_table_pair",
                    columnNames = {"reservation_id", "table_id"}
            )
        }
)
public class ReservationTable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "restaurant_id", nullable = false)
    private Long restaurantId;

    // Each composite association shares restaurant_id, so the columns are written through scalar fields.
    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "table_id", nullable = false)
    private Long tableId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(
                name = "restaurant_id",
                referencedColumnName = "restaurant_id",
                nullable = false,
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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(
                name = "restaurant_id",
                referencedColumnName = "restaurant_id",
                nullable = false,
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

    // nullable when assigned automatically by the system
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
            this.assignedAt = LocalDateTime.now();
        }
        if (this.restaurantId == null && this.reservation != null) {
            this.restaurantId = this.reservation.getRestaurantId();
        }
        if (this.reservation != null) {
            this.reservationId = this.reservation.getId();
        }
        if (this.diningTable != null) {
            this.tableId = this.diningTable.getId();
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
        this.reservationId = reservation != null ? reservation.getId() : null;
        if (reservation != null && reservation.getRestaurantId() != null) {
            this.restaurantId = reservation.getRestaurantId();
        }
    }

    public DiningTable getDiningTable() {
        return diningTable;
    }

    public void setDiningTable(DiningTable diningTable) {
        this.diningTable = diningTable;
        this.tableId = diningTable != null ? diningTable.getId() : null;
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
