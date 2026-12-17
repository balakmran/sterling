package com.example.books;

public record Author(String name, String country) {
    public String display() {
        return name + " (" + country + ")";
    }
}
