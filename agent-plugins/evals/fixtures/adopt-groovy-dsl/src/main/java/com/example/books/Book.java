package com.example.books;

public record Book(String isbn, String title, Author author, Price price) {
    public boolean isDiscounted(Price threshold) {
        return price.cents() < threshold.cents();
    }
}
