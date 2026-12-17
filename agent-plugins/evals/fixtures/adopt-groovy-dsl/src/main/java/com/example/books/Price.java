package com.example.books;

public record Price(int cents, String currency) {
    public Price add(Price other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Currency mismatch");
        }
        return new Price(cents + other.cents(), currency);
    }
}
