package com.shoplite.order.ordering;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public record OrderDetailsResponse(OrderResponse order, List<Note> notes) {

    public record Note(Long id, String text, Instant createdAt){
    }

    static OrderDetailsResponse from(Order order) {
        List<Note> notes = order.getNotes().stream()
                .map(note -> new Note(note.getId(), note.getText(), note.getCreatedAt()))
                .toList();
        return new OrderDetailsResponse(OrderResponse.from(order), notes);
    }

}
