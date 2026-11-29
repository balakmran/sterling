package com.example.calc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CalcTest {
  @Test
  void doublesANumber() {
    assertThat(new Calc().twice(4)).isEqualTo(8);
  }
}
