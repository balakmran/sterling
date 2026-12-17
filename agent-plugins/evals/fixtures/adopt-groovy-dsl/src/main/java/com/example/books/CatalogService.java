package com.example.books;

import java.util.List;

public class CatalogService {
    private final Catalog catalog;

    public CatalogService(Catalog catalog) {
        this.catalog = catalog;
    }

    public Price totalForAuthor(String authorName, String currency) {
        List<Book> found = catalog.byAuthor(authorName);
        Price total = new Price(0, currency);
        for (Book book : found) {
            total = total.add(book.price());
        }
        return total;
    }

    public Receipt issueReceipt(String authorName, String currency) {
        List<Book> found = catalog.byAuthor(authorName);
        return new Receipt(authorName, found.size(), totalForAuthor(authorName, currency));
    }
}
