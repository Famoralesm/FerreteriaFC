package com.ferreteria.fc.domain.repository;

import com.ferreteria.fc.persistence.entity.PurchaseItem;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PurchaseItemRepository extends JpaRepository<PurchaseItem, Long> {

    List<PurchaseItem> findByPurchaseIdOrderByIdAsc(Long purchaseId);

    @Query("""
            SELECT item
            FROM PurchaseItem item
            JOIN FETCH item.purchase purchase
            WHERE item.product.id = :productId
              AND purchase.status = com.ferreteria.fc.domain.enums.PurchaseStatus.RECEIVED
            ORDER BY purchase.purchaseDate DESC, purchase.receivedAt DESC, purchase.id DESC
            """)
    List<PurchaseItem> findLatestReceivedByProductId(
            @Param("productId") Long productId,
            Pageable pageable
    );
}
