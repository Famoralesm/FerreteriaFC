package com.ferreteria.fc.domain.dto.mapper;

import com.ferreteria.fc.domain.dto.request.UpdateOrderRequest;
import com.ferreteria.fc.domain.dto.response.OrderItemResponse;
import com.ferreteria.fc.domain.dto.response.OrderResponse;
import com.ferreteria.fc.domain.dto.response.UserResponse;
import com.ferreteria.fc.domain.dto.utils.WazeUtils;
import com.ferreteria.fc.persistence.entity.Order;
import com.ferreteria.fc.persistence.entity.OrderItem;
import com.ferreteria.fc.persistence.entity.User;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class OrderMapper {

    public OrderResponse toResponse(Order order) {
        if (order == null) {
            return null;
        }

        return OrderResponse.builder()
                .id(order.getId())
                .orderNumber(order.getOrderNumber())
                .deliveryDate(order.getDeliveryDate())
                .customerName(order.getCustomerName())
                .customerRut(order.getCustomerRut())
                .customerBusinessName(order.getCustomerBusinessName())
                .customerGiro(order.getCustomerGiro())
                .customerEmail(order.getCustomerEmail())
                .phone(order.getPhone())
                .address(order.getAddress())
                .city(order.getCity())
                .commune(order.getCommune())
                .wazeLink(order.getWazeLink())
                .paymentMethod(order.getPaymentMethod())
                .paymentStatus(order.getPaymentStatus())
                .paymentReceivedAt(order.getPaymentReceivedAt())
                .paymentReceivedBy(toUserResponse(order.getPaymentReceivedBy()))
                .paymentReversedAt(order.getPaymentReversedAt())
                .paymentReversedBy(toUserResponse(order.getPaymentReversedBy()))
                .paymentReversalReason(order.getPaymentReversalReason())
                .rejectionReason(order.getRejectionReason())
                .rejectionProductsReturned(order.isRejectionProductsReturned())
                .rejectionMoneyReturned(order.isRejectionMoneyReturned())
                .status(order.getStatus())
                .notes(order.getNotes())
                .totalAmount(order.getTotalAmount())
                .createdAt(order.getCreatedAt())
                .updatedAt(order.getUpdatedAt())
                .statusChangedAt(order.getStatusChangedAt())
                .createdBy(toUserResponse(order.getCreatedBy()))
                .storeId(order.getStore() != null ? order.getStore().getId() : null)
                .items(toItemResponse(order.getItems()))
                .build();
    }

    public List<OrderResponse> toListResponse(List<Order> list) {
        List<OrderResponse> response = new ArrayList<>();
        if (list != null) {
            for (Order order : list) {
                response.add(toResponse(order));
            }
        }
        return response;
    }

    private UserResponse toUserResponse(User user) {
        if (user == null) {
            return null;
        }

        return UserResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole().name())
                .build();
    }

    private List<OrderItemResponse> toItemResponse(List<OrderItem> items) {
        return items.stream()
                .map(item -> {
                    BigDecimal factor = item.getConversionFactorSnapshot() != null
                            ? item.getConversionFactorSnapshot()
                            : BigDecimal.ONE;
                    BigDecimal quantity = item.getQuantity() != null
                            ? item.getQuantity()
                            : BigDecimal.ZERO;

                    return OrderItemResponse.builder()
                            .id(item.getId())
                            .productId(item.getProduct() == null ? null : item.getProduct().getId())
                            .productName(item.getProductName())
                            .quantity(quantity)
                            .unitId(item.getUnitIdSnapshot())
                            .unitCode(item.getUnitCodeSnapshot())
                            .unitName(item.getUnitNameSnapshot())
                            .conversionFactor(factor)
                            .quantityInBaseUnit(quantity.multiply(factor))
                            .costPriceSnapshot(item.getCostPriceSnapshot())
                            .unitPrice(item.getUnitPrice())
                            .totalPrice(item.getTotalPrice())
                            .wholesaleApplied(item.isWholesaleApplied())
                            .pricingType(item.getPricingType())
                            .build();
                })
                .toList();
    }

    public Order toEntity(UpdateOrderRequest request) {
        if (request == null) {
            return null;
        }

        Order order = new Order();
        order.setCustomerName(request.getCustomerName());
        order.setCustomerRut(request.getCustomerRut());
        order.setCustomerBusinessName(request.getCustomerBusinessName());
        order.setCustomerGiro(request.getCustomerGiro());
        order.setCustomerEmail(request.getCustomerEmail());
        order.setPhone(request.getPhone());
        order.setAddress(request.getAddress());
        order.setCity(request.getCity());
        order.setCommune(request.getCommune());
        order.setDeliveryDate(request.getDeliveryDate());
        order.setPaymentMethod(request.getPaymentMethod());
        order.setStatus(request.getStatus());
        order.setNotes(request.getNotes());

        List<OrderItem> items = request.getItems().stream()
                .map(item -> OrderItem.builder()
                        .productName(item.getProductName())
                        .quantity(item.getQuantity())
                        .unitCodeSnapshot("BASE")
                        .unitNameSnapshot("Unidad base")
                        .conversionFactorSnapshot(BigDecimal.ONE)
                        .unitPrice(item.getUnitPrice())
                        .totalPrice(item.getUnitPrice().multiply(item.getQuantity()))
                        .build())
                .toList();

        items.forEach(item -> item.setOrder(order));
        order.setItems(items);
        order.setTotalAmount(items.stream()
                .map(OrderItem::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        order.setWazeLink(request.getAddress() == null || request.getAddress().isBlank()
                ? null : WazeUtils.generateLink(request.getAddress()));

        return order;
    }
}
