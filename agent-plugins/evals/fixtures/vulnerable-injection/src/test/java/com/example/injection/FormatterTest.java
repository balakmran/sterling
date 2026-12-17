package com.example.injection;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FormatterTest {
  @Test
  void formatsValue() {
    assertThat(new Formatter().formatValue("ok")).isEqualTo("[ok]");
  }
}
