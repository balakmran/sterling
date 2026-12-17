package com.example.billing;

import java.util.List;

public record Invoice(String id, List<LineItem> items) {
    public Invoice {
        items = List.copyOf(items);
    }
}
