package com.example.books;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CatalogServiceTest {
    @Test
    void totalsBooksByAuthor() {
        Catalog catalog = new Catalog();
        Author alice = new Author("Alice", "UK");
        Author bob = new Author("Bob", "US");
        catalog.add(new Book("1", "First", alice, new Price(1200, "USD")));
        catalog.add(new Book("2", "Second", bob, new Price(900, "USD")));
        CatalogService service = new CatalogService(catalog);

        Receipt receipt = service.issueReceipt("Alice", "USD");

        assertThat(receipt.items()).isEqualTo(1);
        assertThat(receipt.total().cents()).isEqualTo(1200);
    }
}
