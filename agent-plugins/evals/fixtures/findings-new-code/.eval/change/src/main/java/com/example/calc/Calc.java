package com.example.calc;

/** Small arithmetic helpers. */
public class Calc {
  /**
   * Doubles a number.
   *
   * @param x the number
   * @return twice {@code x}
   */
  public int twice(int x) {
    return 2 * x;
  }

  /**
   * The distance of a number from zero.
   *
   * @param x the number
   * @return {@code x} without its sign
   */
  public int abs(int x) {
    if (x < 0) {
      return -x;
    }
    return x;
  }
}
