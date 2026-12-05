package com.shoplite.order;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @EntityGraph(attributePaths = {"items","items.product"})
    Optional<Order> findWithItemsById(Long id);

    @Query("select o from Order o left join fetch o.notes where o.id = :id")
    Optional<Order> findWithNotesById(Long id);

    @Query("select o from Order o left join fetch o.items i left join fetch i.product " +
            "where o.customerEmail = :email order by o.placedAt desc")
    List<Order> findWithItemsByCustomerEmail(String email);

    @Query("""
            select new com.shoplite.order.OrderSummary(
                o.id, o.placedAt, o.status, count(i), coalesce(sum(i.unitPrice * i.quantity), 0))
            from Order o left join o.items i
            where o.customerEmail = :email
            group by o.id, o.placedAt, o.status
            order by o.placedAt desc
            """)
    List<OrderSummary> findSummariesByCustomerEmail(String email);

    Window<Order> findByCustomerEmailOrderByPlacedAtDescIdDesc(String customerEmail,
                                                               ScrollPosition position,
                                                               Limit limit);
}
