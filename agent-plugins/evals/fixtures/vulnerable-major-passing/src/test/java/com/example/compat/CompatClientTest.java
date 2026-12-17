package com.example.compat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CompatClientTest {
  @Test
  void greetsUser() {
    assertThat(new CompatClient().hello("world")).isEqualTo("hello world");
  }
}
