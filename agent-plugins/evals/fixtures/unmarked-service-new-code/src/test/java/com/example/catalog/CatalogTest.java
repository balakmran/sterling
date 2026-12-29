package com.example.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CatalogTest {
  private final Catalog catalog = new Catalog();

  @Test
  void findsAProductBySku() {
    catalog.add(new Product("W-1", "Widget", "small blue"));

    Product found = catalog.find("W-1");

    assertThat(found).isNotNull();
    assertThat(found.name()).isEqualTo("Widget");
    assertThat(found.sku()).isEqualTo("W-1");
    assertThat(found.description()).isEqualTo("small blue");
  }

  @Test
  void findsNothingForAnUnknownSku() {
    assertThat(catalog.find("nope")).isNull();
  }

  @Test
  void firstIsTheOneAddedFirst() {
    assertThat(catalog.first()).isNull();

    catalog.add(new Product("W-1", "Widget", null));
    catalog.add(new Product("G-2", "Gadget", null));

    assertThat(catalog.first().getKey()).isEqualTo("W-1");
  }

  @Test
  void keywordsSplitTheDescription() {
    catalog.add(new Product("W-1", "Widget", "small blue"));
    catalog.add(new Product("G-2", "Gadget", null));

    assertThat(catalog.keywords("W-1")).containsExactly("small", "blue");
    assertThat(catalog.keywords("G-2")).isNull();
    assertThat(catalog.keywords("nope")).isNull();
  }
}
