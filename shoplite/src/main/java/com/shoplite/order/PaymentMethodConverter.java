package com.shoplite.order;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter(autoApply = true)
public class PaymentMethodConverter implements AttributeConverter<PaymentMethod, String> {

    @Override
    public String convertToDatabaseColumn(PaymentMethod method) {
        return method == null ? null : method.getCode();
    }

    @Override
    public PaymentMethod convertToEntityAttribute(String code) {
        return code == null? null : PaymentMethod.fromCode(code);
    }
}
