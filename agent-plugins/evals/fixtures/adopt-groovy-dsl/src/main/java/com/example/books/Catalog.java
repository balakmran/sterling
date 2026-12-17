package com.example.books;

import java.util.ArrayList;
import java.util.List;

public class Catalog {
    private final List<Book> books = new ArrayList<>();

    public void add(Book book) {
        books.add(book);
    }

    public List<Book> byAuthor(String authorName) {
        List<Book> matches = new ArrayList<>();
        for (Book book : books) {
            if (book.author().name().equals(authorName)) {
                matches.add(book);
            }
        }
        return List.copyOf(matches);
    }
}
