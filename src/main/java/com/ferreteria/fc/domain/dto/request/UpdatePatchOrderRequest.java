package com.ferreteria.fc.domain.dto.request;

import com.ferreteria.fc.domain.enums.OrderStatus;
import com.ferreteria.fc.domain.enums.PaymentMethod;
import lombok.*;

import java.time.LocalDate;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UpdatePatchOrderRequest {
    private LocalDate deliveryDate;

    private String customerName;

    private String customerRut;

    private String customerBusinessName;

    private String customerGiro;

    private String customerEmail;

    private String phone;

    private String address;

    private String city;

    private String commune;

    private PaymentMethod paymentMethod;

    private String notes;

    private OrderStatus status;

    private String rejectionReason;

    private Boolean productsReturned;

    private Boolean moneyReturned;
}
