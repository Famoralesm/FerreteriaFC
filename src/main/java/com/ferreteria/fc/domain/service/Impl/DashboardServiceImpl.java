package com.ferreteria.fc.domain.service.Impl;

import com.ferreteria.fc.domain.dto.response.DashboardOrderStatusResponse;
import com.ferreteria.fc.domain.dto.response.DashboardProductStatusResponse;
import com.ferreteria.fc.domain.dto.response.DashboardResponse;
import com.ferreteria.fc.domain.repository.DashboardRepository;
import com.ferreteria.fc.domain.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class DashboardServiceImpl implements DashboardService {

    private final DashboardRepository dashboardRepository;

    @Override
    public DashboardResponse getDashboard() {
        java.math.BigDecimal ventasNetas = dashboardRepository.getVentasNetasHoy();
        java.math.BigDecimal costoVentas = dashboardRepository.getCostoVentasHoy();
        java.math.BigDecimal utilidad = ventasNetas.subtract(costoVentas);
        java.math.BigDecimal margen = ventasNetas.signum() <= 0
                ? java.math.BigDecimal.ZERO
                : utilidad.multiply(new java.math.BigDecimal("100"))
                    .divide(ventasNetas, 2, java.math.RoundingMode.HALF_UP);

        return DashboardResponse.builder()
                .ventasHoy(dashboardRepository.getVentasHoy())
                .ventasNetasHoy(ventasNetas)
                .costoVentasHoy(costoVentas)
                .utilidadBrutaHoy(utilidad)
                .margenBrutoHoy(margen)
                .lineasSinCostoHoy(dashboardRepository.getLineasSinCostoHoy())
                .pedidosPendientes(dashboardRepository.getPedidosPendientes())
                .clientes(dashboardRepository.getClientes())
                .productos(dashboardRepository.getProductos())
                .build();
    }

    @Override
    public DashboardOrderStatusResponse getOrdersByStatusAndPeriod(
            Long storeId,
            LocalDateTime from,
            LocalDateTime to
    ) {
        return dashboardRepository.getOrdersByStatusAndPeriod(storeId, from, to);
    }

    @Override
    public DashboardProductStatusResponse getProductStatusByStore(Long storeId) {
        return dashboardRepository.getProductStatusByStore(storeId);
    }
}
