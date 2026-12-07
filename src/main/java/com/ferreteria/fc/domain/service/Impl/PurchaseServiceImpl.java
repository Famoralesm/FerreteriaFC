package com.ferreteria.fc.domain.service.Impl;

import com.ferreteria.fc.domain.enums.InventoryCountStatus;
import com.ferreteria.fc.domain.enums.MovementType;
import com.ferreteria.fc.domain.enums.PurchaseStatus;
import com.ferreteria.fc.domain.enums.Role;
import com.ferreteria.fc.domain.repository.*;
import com.ferreteria.fc.domain.service.PurchaseService;
import com.ferreteria.fc.domain.service.AuditLogService;
import com.ferreteria.fc.dto.purchase.PurchaseItemRequest;
import com.ferreteria.fc.dto.purchase.PurchaseItemResponse;
import com.ferreteria.fc.dto.purchase.PurchaseRequest;
import com.ferreteria.fc.dto.purchase.PurchaseResponse;
import com.ferreteria.fc.persistence.entity.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.LinkedHashMap;

@Service
@Transactional
public class PurchaseServiceImpl implements PurchaseService {

    private static final BigDecimal FACTOR_UNIDAD_BASE = BigDecimal.ONE;
    private static final BigDecimal MAX_CANTIDAD = new BigDecimal("9999999999.9999");
    private static final String TIPO_REFERENCIA_COMPRA = "PURCHASE";

    private final PurchaseRepository purchaseRepository;
    private final PurchaseItemRepository purchaseItemRepository;
    private final SupplierRepository supplierRepository;
    private final StoreRepository storeRepository;
    private final ProductRepository productRepository;
    private final ProductUnitRepository productUnitRepository;
    private final ProductStockRepository productStockRepository;
    private final InventoryMovementRepository inventoryMovementRepository;
    private final InventoryCountRepository inventoryCountRepository;
    private final AuditLogService auditLogService;

    public PurchaseServiceImpl(
            PurchaseRepository purchaseRepository,
            PurchaseItemRepository purchaseItemRepository,
            SupplierRepository supplierRepository,
            StoreRepository storeRepository,
            ProductRepository productRepository,
            ProductUnitRepository productUnitRepository,
            ProductStockRepository productStockRepository,
            InventoryMovementRepository inventoryMovementRepository,
            InventoryCountRepository inventoryCountRepository,
            AuditLogService auditLogService
    ) {
        this.purchaseRepository = purchaseRepository;
        this.purchaseItemRepository = purchaseItemRepository;
        this.supplierRepository = supplierRepository;
        this.storeRepository = storeRepository;
        this.productRepository = productRepository;
        this.productUnitRepository = productUnitRepository;
        this.productStockRepository = productStockRepository;
        this.inventoryMovementRepository = inventoryMovementRepository;
        this.inventoryCountRepository = inventoryCountRepository;
        this.auditLogService = auditLogService;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PurchaseResponse> getAll(User usuario) {
        validarUsuario(usuario);
        List<Purchase> purchases = usuario.getRole() == Role.ADMIN
                ? purchaseRepository.findAllByOrderByCreatedAtDesc()
                : purchaseRepository.findBySucursalIdOrderByCreatedAtDesc(
                        usuario.getSucursal() != null ? usuario.getSucursal().getId() : -1L
                );
        return purchases.stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PurchaseResponse getById(Long purchaseId, User usuario) {
        validarUsuario(usuario);
        if (purchaseId == null || purchaseId <= 0) {
            throw new IllegalArgumentException("Debe indicar una compra válida");
        }
        Purchase purchase = purchaseRepository.findWithDetailsById(purchaseId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Compra no encontrada: " + purchaseId
                ));
        validarSucursalAutorizada(purchase.getSucursal().getId(), usuario);
        return toResponse(purchase);
    }

    @Override
    public PurchaseResponse register(PurchaseRequest request, User usuario) {
        validarUsuario(usuario);

        Supplier supplier = supplierRepository.findById(request.supplierId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Proveedor no encontrado: " + request.supplierId()
                ));

        if (!Boolean.TRUE.equals(supplier.getActivo())) {
            throw new IllegalArgumentException(
                    "No se pueden registrar compras para un proveedor inactivo"
            );
        }

        Long sucursalId = resolverSucursalId(request, usuario);
        Store sucursal = storeRepository.findById(sucursalId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Sucursal no encontrada: " + sucursalId
                ));

        if (!Boolean.TRUE.equals(sucursal.getActiva())) {
            throw new IllegalArgumentException(
                    "No se pueden registrar compras para una sucursal inactiva"
            );
        }

        if (request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException(
                    "La compra debe incluir al menos un producto"
            );
        }

        Purchase purchase = Purchase.builder()
                .supplier(supplier)
                .sucursal(sucursal)
                .documentType(normalizarTexto(request.documentType()))
                .documentNumber(normalizarTexto(request.documentNumber()))
                .purchaseDate(request.purchaseDate())
                .status(PurchaseStatus.PENDING_RECEIPT)
                .notes(normalizarTexto(request.notes()))
                .createdBy(usuario)
                .total(BigDecimal.ZERO)
                .items(new ArrayList<>())
                .build();

        BigDecimal total = BigDecimal.ZERO;

        for (PurchaseItemRequest itemRequest : request.items()) {
            PurchaseItem item = construirDetalle(purchase, itemRequest);
            purchase.getItems().add(item);
            total = total.add(item.getSubtotal());
        }

        if (total.precision() > 15 || total.scale() > 2) {
            throw new IllegalArgumentException(
                    "El total de la compra supera el límite permitido"
            );
        }

        purchase.setTotal(total.setScale(2, RoundingMode.HALF_UP));

        // Registrar la compra no modifica ProductStock ni crea InventoryMovement.
        Purchase saved = purchaseRepository.save(purchase);
        Map<String, Object> createdValues = purchaseAuditValues(saved);
        createdValues.put("items", purchaseItemsAuditSnapshot(saved));
        auditLogService.record(
                "PURCHASES", "PURCHASE", saved.getId().toString(), "CREATED",
                usuario, saved.getSucursal(), null, createdValues,
                "Compra #" + saved.getId() + " registrada como pendiente de recepción", "WEB"
        );
        return toResponse(saved);
    }

    @Override
    public PurchaseResponse update(Long purchaseId, PurchaseRequest request, User usuario) {
        validarUsuario(usuario);
        if (purchaseId == null || purchaseId <= 0) {
            throw new IllegalArgumentException("Debe indicar una compra válida");
        }

        Purchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new IllegalArgumentException("Compra no encontrada: " + purchaseId));
        Map<String, Object> previousValues = purchaseAuditValues(purchase);
        List<Map<String, Object>> previousItems = purchaseItemsAuditSnapshot(purchase);

        if (purchase.getStatus() != PurchaseStatus.PENDING_RECEIPT) {
            throw new IllegalStateException("Solo se pueden editar compras pendientes de recepción");
        }
        validarSucursalAutorizada(purchase.getSucursal().getId(), usuario);

        if (request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException("La compra debe incluir al menos un producto");
        }

        Supplier supplier = supplierRepository.findById(request.supplierId())
                .orElseThrow(() -> new IllegalArgumentException("Proveedor no encontrado: " + request.supplierId()));
        if (!Boolean.TRUE.equals(supplier.getActivo())) {
            throw new IllegalArgumentException("No se pueden registrar compras para un proveedor inactivo");
        }

        Long sucursalId = resolverSucursalId(request, usuario);
        Store sucursal = storeRepository.findById(sucursalId)
                .orElseThrow(() -> new IllegalArgumentException("Sucursal no encontrada: " + sucursalId));
        if (!Boolean.TRUE.equals(sucursal.getActiva())) {
            throw new IllegalArgumentException("No se pueden registrar compras para una sucursal inactiva");
        }
        validarSucursalAutorizada(sucursalId, usuario);

        purchase.setSupplier(supplier);
        purchase.setSucursal(sucursal);
        purchase.setDocumentType(normalizarTexto(request.documentType()));
        purchase.setDocumentNumber(normalizarTexto(request.documentNumber()));
        purchase.setPurchaseDate(request.purchaseDate());
        purchase.setNotes(normalizarTexto(request.notes()));

        // orphanRemoval elimina los detalles anteriores; los nuevos se reconstruyen
        // desde el catálogo para recalcular conversiones y subtotales en servidor.
        purchase.getItems().clear();
        BigDecimal total = BigDecimal.ZERO;
        for (PurchaseItemRequest itemRequest : request.items()) {
            PurchaseItem item = construirDetalle(purchase, itemRequest);
            purchase.getItems().add(item);
            total = total.add(item.getSubtotal());
        }
        if (total.precision() > 15 || total.scale() > 2) {
            throw new IllegalArgumentException("El total de la compra supera el límite permitido");
        }
        purchase.setTotal(total.setScale(2, RoundingMode.HALF_UP));
        Purchase saved = purchaseRepository.save(purchase);
        Map<String, Object> newValues = purchaseAuditValues(saved);
        newValues.put("items", purchaseItemsAuditSnapshot(saved));
        auditLogService.record(
                "PURCHASES", "PURCHASE", saved.getId().toString(), "UPDATED",
                usuario, saved.getSucursal(), previousValues, newValues,
                "Compra #" + saved.getId() + " modificada antes de su recepción", "WEB"
        );
        return toResponse(saved);
    }

    @Override
    public void delete(Long purchaseId, User usuario) {
        validarUsuario(usuario);
        if (purchaseId == null || purchaseId <= 0) {
            throw new IllegalArgumentException("Debe indicar una compra válida");
        }

        Purchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new IllegalArgumentException("Compra no encontrada: " + purchaseId));

        if (purchase.getStatus() != PurchaseStatus.PENDING_RECEIPT) {
            throw new IllegalStateException(
                    "Solo se pueden descartar compras pendientes. Las compras recibidas conservan su trazabilidad de inventario"
            );
        }
        validarSucursalAutorizada(purchase.getSucursal().getId(), usuario);

        if (inventoryMovementRepository.existsByTipoReferenciaAndReferenciaId(TIPO_REFERENCIA_COMPRA, purchaseId)) {
            throw new IllegalStateException(
                    "No se puede eliminar la compra porque tiene movimientos de inventario asociados"
            );
        }

        // Se conserva el evento antes de eliminar la compra pendiente.
        auditLogService.record(
                "PURCHASES", "PURCHASE", purchase.getId().toString(), "DELETED",
                usuario, purchase.getSucursal(),
                purchaseAuditValues(purchase),
                Map.of("deleted", true),
                "Compra pendiente #" + purchase.getId() + " descartada",
                "WEB"
        );
        // Purchase.items usa cascade ALL + orphanRemoval: los detalles se eliminan junto con la compra.
        purchaseRepository.delete(purchase);
    }

    @Override
    public PurchaseResponse receive(Long purchaseId, User usuario) {
        validarUsuario(usuario);

        if (purchaseId == null || purchaseId <= 0) {
            throw new IllegalArgumentException("Debe indicar una compra válida");
        }

        // El bloqueo evita que dos solicitudes reciban la misma compra simultáneamente.
        Purchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Compra no encontrada: " + purchaseId
                ));

        if (purchase.getStatus() != PurchaseStatus.PENDING_RECEIPT) {
            throw new IllegalStateException(
                    "Solo se pueden recibir compras pendientes. Estado actual: "
                            + purchase.getStatus()
            );
        }

        Long sucursalId = purchase.getSucursal().getId();
        validarSucursalAutorizada(sucursalId, usuario);

        if (inventoryCountRepository.existsBySucursalIdAndStatus(
                sucursalId, InventoryCountStatus.IN_PROGRESS)) {
            throw new IllegalStateException(
                    "No se puede recibir la compra mientras exista un inventario físico en curso"
            );
        }

        if (purchase.getItems() == null || purchase.getItems().isEmpty()) {
            throw new IllegalStateException(
                    "La compra no contiene productos para recibir"
            );
        }

        // Se consolidan líneas repetidas del mismo producto para crear un movimiento único.
        // TreeMap mantiene un orden estable de bloqueo y reduce el riesgo de deadlocks.
        Map<Long, BigDecimal> cantidadesPorProducto = new TreeMap<>();

        for (PurchaseItem item : purchase.getItems()) {
            BigDecimal cantidad = item.getQuantityBaseUnit();

            if (cantidad == null
                    || cantidad.compareTo(BigDecimal.ZERO) <= 0
                    || cantidad.compareTo(MAX_CANTIDAD) > 0) {
                throw new IllegalStateException(
                        "La cantidad convertida no es válida para el producto "
                                + item.getProductSkuSnapshot()
                );
            }

            cantidadesPorProducto.merge(
                    item.getProduct().getId(),
                    cantidad,
                    BigDecimal::add
            );
        }

        for (Map.Entry<Long, BigDecimal> entry : cantidadesPorProducto.entrySet()) {
            Long productId = entry.getKey();
            BigDecimal cantidadEntrada = entry.getValue()
                    .setScale(4, RoundingMode.UNNECESSARY);

            if (cantidadEntrada.compareTo(MAX_CANTIDAD) > 0) {
                throw new IllegalArgumentException(
                        "La cantidad total supera el límite permitido para el producto "
                                + productId
                );
            }

            Product product = productRepository.findByIdForUpdate(productId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Producto no encontrado: " + productId
                    ));

            if (!Boolean.TRUE.equals(product.getActive())) {
                throw new IllegalArgumentException(
                        "No se puede recibir un producto inactivo: " + product.getSku()
                );
            }

            ProductStock productStock = productStockRepository
                    .findByProductoAndSucursalForUpdate(productId, sucursalId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "El producto " + product.getSku()
                                    + " no tiene inventario inicializado en "
                                    + purchase.getSucursal().getNombre()
                    ));

            boolean movimientoExiste = inventoryMovementRepository
                    .existsByProductoIdAndSucursalIdAndTipoMovimientoAndTipoReferenciaAndReferenciaId(
                            productId,
                            sucursalId,
                            MovementType.ENTRY,
                            TIPO_REFERENCIA_COMPRA,
                            purchaseId
                    );

            if (movimientoExiste) {
                throw new IllegalStateException(
                        "Ya existe un movimiento de recepción para el producto "
                                + product.getSku() + " en esta compra"
                );
            }

            BigDecimal stockAnterior = productStock.getStock() != null
                    ? productStock.getStock()
                    : BigDecimal.ZERO;
            BigDecimal stockNuevo = stockAnterior.add(cantidadEntrada);

            if (stockNuevo.compareTo(MAX_CANTIDAD) > 0) {
                throw new IllegalArgumentException(
                        "La recepción supera el límite de stock permitido para "
                                + product.getSku()
                );
            }

            productStock.setStock(stockNuevo);
            productStockRepository.save(productStock);

            InventoryMovement movement = InventoryMovement.builder()
                    .producto(product)
                    .sucursal(purchase.getSucursal())
                    .tipoMovimiento(MovementType.ENTRY)
                    .cantidad(cantidadEntrada)
                    .stockAnterior(stockAnterior)
                    .stockNuevo(stockNuevo)
                    .motivo("Recepción de compra #" + purchaseId)
                    .tipoReferencia(TIPO_REFERENCIA_COMPRA)
                    .referenciaId(purchaseId)
                    .usuario(usuario)
                    .build();

            InventoryMovement savedMovement = inventoryMovementRepository.save(movement);
            auditLogService.record(
                    "INVENTORY", "INVENTORY_MOVEMENT", savedMovement.getId().toString(),
                    "STOCK_MOVED", usuario, purchase.getSucursal(),
                    Map.of("stock", stockAnterior),
                    Map.of(
                            "stock", stockNuevo,
                            "movementType", MovementType.ENTRY.name(),
                            "quantity", cantidadEntrada,
                            "referenceType", TIPO_REFERENCIA_COMPRA,
                            "referenceId", purchaseId
                    ),
                    "Entrada de inventario por recepción de compra #" + purchaseId
                            + " para producto " + product.getSku(),
                    "PURCHASE_RECEIPT"
            );
        }

        purchase.setStatus(PurchaseStatus.RECEIVED);
        purchase.setReceivedBy(usuario);
        purchase.setReceivedAt(LocalDateTime.now());

        // Recalcula el precio de venta en unidad base si el producto tiene porcentaje objetivo configurado.
        for (Long productId : cantidadesPorProducto.keySet()) {
            Product product = productRepository.findByIdForUpdate(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Producto no encontrado: " + productId));
            BigDecimal targetPercentage = product.getTargetProfitPercentage();
            if (targetPercentage == null) continue;

            PurchaseItem latestPurchaseItem = purchaseItemRepository
                    .findLatestReceivedByProductId(productId, org.springframework.data.domain.PageRequest.of(0, 1))
                    .stream().findFirst()
                    .orElseThrow(() -> new IllegalStateException("No se pudo determinar el costo neto recibido de " + product.getSku()));
            BigDecimal previousPrice = product.getPrice();
            BigDecimal costNetBaseUnit = latestPurchaseItem.getUnitPurchasePrice()
                    .divide(latestPurchaseItem.getConversionFactorSnapshot(), 6, RoundingMode.HALF_UP);
            BigDecimal saleNet = costNetBaseUnit.multiply(
                    BigDecimal.ONE.add(targetPercentage.divide(new BigDecimal("100"), 8, RoundingMode.HALF_UP)));
            BigDecimal saleGross = saleNet.multiply(new BigDecimal("1.19")).setScale(0, RoundingMode.HALF_UP);
            product.setPrice(saleGross);
            productRepository.save(product);
            auditLogService.recordForCurrentUser(
                    "PRODUCTS", "PRODUCT", product.getId().toString(), "PRICE_RECALCULATED", null,
                    Map.of("price", previousPrice, "targetProfitPercentage", targetPercentage),
                    Map.of("price", saleGross, "targetProfitPercentage", targetPercentage),
                    "Precio recalculado al recibir compra #" + purchaseId, "PURCHASE_RECEIPT"
            );
        }

        Purchase saved = purchaseRepository.save(purchase);
        auditLogService.record(
                "PURCHASES", "PURCHASE", saved.getId().toString(), "RECEIVED",
                usuario, saved.getSucursal(),
                Map.of("status", PurchaseStatus.PENDING_RECEIPT.name()),
                Map.of(
                        "status", PurchaseStatus.RECEIVED.name(),
                        "receivedAt", saved.getReceivedAt().toString(),
                        "total", saved.getTotal(),
                        "movementCount", cantidadesPorProducto.size()
                ),
                "Compra #" + saved.getId() + " recibida; stock actualizado",
                "WEB"
        );
        return toResponse(saved);
    }

    private Map<String, Object> purchaseAuditValues(Purchase purchase) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("supplierId", purchase.getSupplier() != null ? purchase.getSupplier().getId() : null);
        values.put("storeId", purchase.getSucursal() != null ? purchase.getSucursal().getId() : null);
        values.put("documentType", purchase.getDocumentType());
        values.put("documentNumber", purchase.getDocumentNumber());
        values.put("purchaseDate", purchase.getPurchaseDate() != null ? purchase.getPurchaseDate().toString() : null);
        values.put("status", purchase.getStatus() != null ? purchase.getStatus().name() : null);
        values.put("total", purchase.getTotal());
        values.put("itemCount", purchase.getItems() != null ? purchase.getItems().size() : 0);
        return values;
    }

    private List<Map<String, Object>> purchaseItemsAuditSnapshot(Purchase purchase) {
        if (purchase.getItems() == null) return List.of();
        return purchase.getItems().stream().map(item -> {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("productId", item.getProduct() != null ? item.getProduct().getId() : null);
            values.put("sku", item.getProductSkuSnapshot());
            values.put("productName", item.getProductNameSnapshot());
            values.put("presentation", item.getUnitNameSnapshot());
            values.put("conversionFactor", item.getConversionFactorSnapshot());
            values.put("quantity", item.getQuantity());
            values.put("unitPurchasePrice", item.getUnitPurchasePrice());
            values.put("subtotal", item.getSubtotal());
            return values;
        }).toList();
    }

    private void validarSucursalAutorizada(Long sucursalId, User usuario) {
        if (usuario.getRole() == Role.ADMIN) {
            return;
        }

        if (usuario.getSucursal() == null
                || !usuario.getSucursal().getId().equals(sucursalId)) {
            throw new IllegalArgumentException(
                    "No tienes permiso para operar compras de otra sucursal"
            );
        }
    }

    private PurchaseItem construirDetalle(
            Purchase purchase,
            PurchaseItemRequest request
    ) {
        if (request == null) {
            throw new IllegalArgumentException(
                    "La compra contiene un detalle vacío"
            );
        }

        validarCantidadYPrecio(request);

        Product product = productRepository.findById(request.productId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Producto no encontrado: " + request.productId()
                ));

        if (!Boolean.TRUE.equals(product.getActive())) {
            throw new IllegalArgumentException(
                    "No se pueden comprar productos inactivos: " + product.getSku()
            );
        }

        ProductUnit productUnit = null;
        BigDecimal conversionFactor = FACTOR_UNIDAD_BASE;
        String unitCode;
        String unitName;

        if (request.productUnitId() != null) {
            if (request.productUnitId() <= 0) {
                throw new IllegalArgumentException(
                        "El ID de la presentación debe ser válido"
                );
            }

            productUnit = productUnitRepository
                    .findByIdAndProductId(request.productUnitId(), product.getId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "La presentación no existe para el producto " + product.getSku()
                    ));

            if (!Boolean.TRUE.equals(productUnit.getActive())) {
                throw new IllegalArgumentException(
                        "La presentación seleccionada está inactiva"
                );
            }

            if (!Boolean.TRUE.equals(productUnit.getPurchaseAllowed())) {
                throw new IllegalArgumentException(
                        "La presentación seleccionada no está habilitada para compras"
                );
            }

            conversionFactor = productUnit.getConversionFactor();
            unitCode = productUnit.getCode();
            unitName = productUnit.getName();
        } else {
            String baseUnit = product.getUnit();
            unitCode = baseUnit != null && !baseUnit.isBlank()
                    ? baseUnit.trim()
                    : "UNIDAD";
            unitName = unitCode;
        }

        if (conversionFactor == null
                || conversionFactor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "El factor de conversión debe ser mayor que cero para " + product.getSku()
            );
        }

        BigDecimal quantity = request.quantity().setScale(4, RoundingMode.UNNECESSARY);
        BigDecimal quantityBaseUnit = quantity
                .multiply(conversionFactor)
                .setScale(4, RoundingMode.HALF_UP);

        if (quantityBaseUnit.compareTo(BigDecimal.ZERO) <= 0
                || quantityBaseUnit.compareTo(MAX_CANTIDAD) > 0) {
            throw new IllegalArgumentException(
                    "La cantidad convertida supera el límite permitido para " + product.getSku()
            );
        }

        BigDecimal unitPrice = request.unitPurchasePrice()
                .setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal subtotal = quantity.multiply(unitPrice)
                .setScale(2, RoundingMode.HALF_UP);

        return PurchaseItem.builder()
                .purchase(purchase)
                .product(product)
                .productUnit(productUnit)
                .productSkuSnapshot(product.getSku())
                .productNameSnapshot(product.getName())
                .unitCodeSnapshot(unitCode)
                .unitNameSnapshot(unitName)
                .conversionFactorSnapshot(conversionFactor.setScale(4, RoundingMode.HALF_UP))
                .quantity(quantity)
                .quantityBaseUnit(quantityBaseUnit)
                .unitPurchasePrice(unitPrice)
                .subtotal(subtotal)
                .build();
    }

    private void validarCantidadYPrecio(PurchaseItemRequest request) {
        if (request.productId() == null || request.productId() <= 0) {
            throw new IllegalArgumentException("Debe indicar un producto válido");
        }

        if (request.quantity() == null
                || request.quantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "La cantidad debe ser mayor que cero"
            );
        }

        if (request.quantity().scale() > 4) {
            throw new IllegalArgumentException(
                    "La cantidad admite como máximo cuatro decimales"
            );
        }

        if (request.unitPurchasePrice() == null
                || request.unitPurchasePrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    "El precio unitario no puede ser negativo"
            );
        }

        if (request.unitPurchasePrice().scale() > 2) {
            throw new IllegalArgumentException(
                    "El precio unitario admite como máximo dos decimales"
            );
        }
    }

    private Long resolverSucursalId(PurchaseRequest request, User usuario) {
        if (usuario.getRole() == Role.ADMIN) {
            if (request.sucursalId() == null || request.sucursalId() <= 0) {
                throw new IllegalArgumentException(
                        "El administrador debe indicar una sucursal válida"
                );
            }
            return request.sucursalId();
        }

        if (usuario.getSucursal() == null) {
            throw new IllegalArgumentException(
                    "El usuario no tiene una sucursal asignada"
            );
        }

        // Los usuarios no administradores siempre registran compras en su sucursal.
        return usuario.getSucursal().getId();
    }

    private void validarUsuario(User usuario) {
        if (usuario == null) {
            throw new IllegalArgumentException(
                    "No se pudo identificar al usuario autenticado"
            );
        }

        if (!usuario.isActive()) {
            throw new IllegalArgumentException(
                    "El usuario se encuentra inactivo"
            );
        }
    }

    private String normalizarTexto(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private PurchaseResponse toResponse(Purchase purchase) {
        List<PurchaseItemResponse> items = purchase.getItems().stream()
                .map(this::toItemResponse)
                .toList();

        return new PurchaseResponse(
                purchase.getId(),
                purchase.getSupplier().getId(),
                purchase.getSupplier().getNombre(),
                purchase.getSucursal().getId(),
                purchase.getDocumentType(),
                purchase.getDocumentNumber(),
                purchase.getPurchaseDate(),
                purchase.getStatus(),
                purchase.getTotal(),
                purchase.getNotes(),
                purchase.getCreatedBy() != null ? purchase.getCreatedBy().getId() : null,
                purchase.getReceivedBy() != null ? purchase.getReceivedBy().getId() : null,
                purchase.getReceivedAt(),
                purchase.getCreatedAt(),
                purchase.getUpdatedAt(),
                items
        );
    }

    private PurchaseItemResponse toItemResponse(PurchaseItem item) {
        return new PurchaseItemResponse(
                item.getId(),
                item.getProduct().getId(),
                item.getProductUnit() != null ? item.getProductUnit().getId() : null,
                item.getProductSkuSnapshot(),
                item.getProductNameSnapshot(),
                item.getUnitCodeSnapshot(),
                item.getUnitNameSnapshot(),
                item.getConversionFactorSnapshot(),
                item.getQuantity(),
                item.getQuantityBaseUnit(),
                item.getUnitPurchasePrice(),
                item.getSubtotal()
        );
    }
}
