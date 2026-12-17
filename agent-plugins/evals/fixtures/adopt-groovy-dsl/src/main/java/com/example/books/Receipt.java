package com.example.books;

public record Receipt(String customer, int items, Price total) {
    public String summary() {
        return customer + ": " + items + " items (" + total.cents() + " " + total.currency() + ")";
    }
}
