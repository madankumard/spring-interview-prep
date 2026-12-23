package com.shoplite.order.ordering;

import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Map;

record OrderFeedCursor(Instant placedAt, Long id) {

    private static final String SEPARATOR = "|";

    static OrderFeedCursor from(KeysetScrollPosition position) {
        Map<String, Object> keys = position.getKeys();
        return new OrderFeedCursor((Instant) keys.get("placedAt"), (Long) keys.get("id"));
    }

    static OrderFeedCursor decode(String token) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            int separator = raw.indexOf(SEPARATOR);
            if (separator < 0) {
                throw new IllegalArgumentException("missing separator");
            }
            return new OrderFeedCursor(
                    Instant.parse(raw.substring(0, separator)),
                    Long.valueOf(raw.substring(separator + 1)));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cursor");
        }
    }

    String encode() {
        String raw = placedAt + SEPARATOR + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    KeysetScrollPosition toPosition() {
        return ScrollPosition.forward(Map.of("placedAt", placedAt, "id", id));
    }
}
