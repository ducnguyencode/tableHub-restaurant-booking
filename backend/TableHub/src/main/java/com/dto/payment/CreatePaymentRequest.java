package com.dto.payment;

public class CreatePaymentRequest {
    private Long reservationId;
    private Long amount;

    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long reservationId) { this.reservationId = reservationId; }

    public Long getAmount() { return amount; }
    public void setAmount(Long amount) { this.amount = amount; }
}