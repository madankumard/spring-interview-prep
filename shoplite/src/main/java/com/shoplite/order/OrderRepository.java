package com.shoplite.order;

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

}
