package com.example.billing;

public record LineItem(String description, int quantity, Money unitPrice) {
    public Money subtotal() {
        return new Money(unitPrice.cents() * quantity, unitPrice.currency());
    }

    public static boolean sameQuantity(Integer first, Integer second) {
        return first == second;
    }
}
