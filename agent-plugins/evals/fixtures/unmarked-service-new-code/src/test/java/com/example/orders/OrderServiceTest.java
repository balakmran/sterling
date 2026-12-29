package com.example.orders;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.catalog.Catalog;
import com.example.catalog.Product;
import org.junit.jupiter.api.Test;

class OrderServiceTest {
  private final Catalog catalog = new Catalog();
  private final OrderService orders = new OrderService(catalog);

  OrderServiceTest() {
    catalog.add(new Product("W-1", "Widget", null));
  }

  @Test
  void describesAnOrderLine() {
    assertThat(orders.describe(new OrderRequest("W-1", 2), null)).isEqualTo("2 x Widget");
  }

  @Test
  void anEmptyOrderIsNothing() {
    assertThat(orders.describe(new OrderRequest("W-1", 0), null)).isEqualTo("nothing");
  }

  @Test
  void addsTheNote() {
    assertThat(orders.describe(new OrderRequest("W-1", 1), "gift")).isEqualTo("1 x Widget (gift)");
  }

  @Test
  void namesAProductOrSaysItIsUnknown() {
    assertThat(orders.nameOf("W-1")).isEqualTo("Widget");
    assertThat(orders.nameOf("nope")).isEqualTo("unknown");
  }
}
