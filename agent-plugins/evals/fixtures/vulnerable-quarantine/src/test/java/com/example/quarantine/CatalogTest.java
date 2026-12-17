package com.example.quarantine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CatalogTest {
  @Test
  void describesCatalog() {
    assertThat(new Catalog().describe()).isEqualTo("quarantine:blocked");
  }
}
