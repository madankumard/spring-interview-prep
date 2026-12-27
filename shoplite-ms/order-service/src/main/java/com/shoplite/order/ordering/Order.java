package com.shoplite.order.ordering;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import com.shoplite.order.common.Address;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "orders_seq")
    @SequenceGenerator(name = "orders_seq", sequenceName = "orders_seq", allocationSize = 50)
    private Long id;

    @Column(name = "customer_email", nullable = false, length = 254)
    private String customerEmail;

    @Column(name = "placed_at", nullable = false)
    private Instant placedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "payment_method", nullable = false, length = 3)
    private PaymentMethod paymentMethod;

    @Embedded
    @AttributeOverride(name = "street", column = @Column(name = "shipping_street", length = 200))
    @AttributeOverride(name = "city", column = @Column(name = "shipping_city", length = 100))
    @AttributeOverride(name = "postalCode", column = @Column(name = "shipping_postal_code", length = 20))
    @AttributeOverride(name = "country", column = @Column(name = "shipping_country", length = 2))
    private Address shippingAddress;

    // Saga state: the stock reservation in product-service this order holds (released when it's cancelled)
    @Column(name = "reservation_id", updatable = false)
    private UUID reservationId;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt")
    private List<OrderNote> notes = new ArrayList<>();

    protected Order() {
    }

    public Order(String customerEmail, Address shippingAddress, PaymentMethod paymentMethod, UUID reservationId) {
        this.customerEmail = customerEmail;
        this.shippingAddress = shippingAddress;
        this.paymentMethod = paymentMethod;
        this.reservationId = reservationId;
        this.status = OrderStatus.PLACED;
        this.placedAt = Instant.now();
    }

    public void addItem(OrderItem item) {
        items.add(item);
        item.setOrder(this);
    }

    public void removeItem(OrderItem item) {
        items.remove(item);
        item.setOrder(null);
    }

    public void addNote(OrderNote note) {
        notes.add(note);
        note.setOrder(this);
    }

    public void markPaid() {
        if (status != OrderStatus.PLACED) {
            throw new IllegalStateException("Order " + id + " cannot be paid in status " + status);
        }
        this.status = OrderStatus.PAID;
    }

    public void markCancelled() {
        if (status != OrderStatus.PLACED) {
            throw new IllegalStateException("Order " + id + " cannot be cancelled in status " + status);
        }
        this.status = OrderStatus.CANCELLED;
    }

    public BigDecimal getTotal() {
        return items.stream()
                .map(OrderItem::getLineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public Long getId() {
        return id;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public Address getShippingAddress() {
        return shippingAddress;
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    public List<OrderNote> getNotes() {
        return Collections.unmodifiableList(notes);
    }

    public UUID getReservationId() {
        return reservationId;
    }
}