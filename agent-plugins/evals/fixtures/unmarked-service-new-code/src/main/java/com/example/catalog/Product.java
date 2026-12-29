package com.example.catalog;

import jakarta.validation.constraints.NotNull;
import org.springframework.lang.Nullable;

/** A product for sale. */
public final class Product {
  @NotNull private final String sku;
  private final String name;
  @Nullable private final String description;

  public Product(String sku, String name, @Nullable String description) {
    this.sku = sku;
    this.name = name;
    this.description = description;
  }

  public String sku() {
    return sku;
  }

  public String name() {
    return name;
  }

  /** The description, or null when the product has none. */
  @Nullable
  public String description() {
    return description;
  }
}
