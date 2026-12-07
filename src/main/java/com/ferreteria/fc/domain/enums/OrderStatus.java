package com.ferreteria.fc.domain.enums;

public enum OrderStatus {
    CREATED,        // creacion de pedido
    PREPARING,      // prepara el pedido
    IN_ROUTE,       // pedido salio a ruta
    DELIVERED,      // pedido despachado
    REJECTED,       // pedido rechazado
    CANCELED        // pedido cancelado
}