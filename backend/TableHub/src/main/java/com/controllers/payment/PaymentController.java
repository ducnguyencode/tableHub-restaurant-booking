package com.controllers.payment;

import com.dto.payment.CreatePaymentRequest;
import com.dto.payment.PaymentWebhookRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    // API 1: Tạo link thanh toán
    @PostMapping("/create-link")
    public ResponseEntity<?> createPaymentLink(@RequestBody CreatePaymentRequest request) {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "SUCCESS");
        response.put("checkoutUrl", "https://pay.payos.vn/web/fake-link-demo");
        response.put("orderCode", request.getReservationId() + "_" + System.currentTimeMillis());
        response.put("amount", request.getAmount());
        
        return ResponseEntity.ok(response);
    }

    // API 2: Nhận kết quả thanh toán từ PayOS (Webhook)
    @PostMapping("/webhook/payos")
    public ResponseEntity<?> handlePayosWebhook(@RequestBody PaymentWebhookRequest request) {
        // In ra Console để biết đã nhận được dữ liệu
        System.out.println("Received webhook for order: " + request.getOrderCode() + " - Status: " + request.getStatus());
        
        Map<String, Object> response = new HashMap<>();
        response.put("status", "OK");
        response.put("message", "Webhook received successfully");
        
        return ResponseEntity.ok(response);
    }
}