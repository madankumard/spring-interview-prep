package com.shoplite.common;

import jakarta.persistence.Embeddable;

@Embeddable
public record Address(String street, String city, String postalCode, String country) {
}
