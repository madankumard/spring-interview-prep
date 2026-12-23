package com.shoplite.order.ordering;

import com.shoplite.order.common.Address;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record PlaceOrderRequest(
        @NotBlank @Email @Size(max = 254) String customerEmail,
        @NotNull @Valid ShippingAddress shippingAddress,
        @NotNull PaymentMethod paymentMethod,
        @NotEmpty @Size(max = 50) List<@Valid Item> items) {

    public record Item(@NotNull Long productId, @Min(1) @Max(100) int quantity) {
    }

    public record ShippingAddress(
            @NotBlank @Size(max = 200) String street,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 20) String postalCode,
            @NotBlank @Pattern(regexp = "[A-Z]{2}") String country) {

        Address toAddress() {
            return new Address(street, city, postalCode, country);
        }
    }
}