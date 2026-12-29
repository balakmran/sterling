package com.example.catalog;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.lang.Nullable;

/** Looks products up by their SKU. */
public final class Catalog {
  private final Map<String, Product> products = new LinkedHashMap<>();

  public void add(Product product) {
    products.put(product.sku(), product);
  }

  /** The product with this SKU, or null when there is none. */
  @Nullable
  public Product find(String sku) {
    return products.get(sku);
  }

  /** The first product added, or null when the catalog is empty. */
  @Nullable
  public Map.Entry<String, Product> first() {
    return products.entrySet().stream().findFirst().orElse(null);
  }

  /** The words of the product's description, or null when it has none. */
  @Nullable
  public String[] keywords(String sku) {
    Product product = products.get(sku);
    if (product == null) {
      return null;
    }
    String description = product.description();
    return description == null ? null : description.split(" ");
  }
}
