package com.example.legacy;

/** Old code nothing tests, with findings from before the gate. */
public class Legacy {
  /**
   * The first number.
   *
   * @return 1
   */
  public int first() {
    return 1;
  }

  /**
   * The second number.
   *
   * @return 2
   */
  public int second() {
    return 2;
  }

  /**
   * The third number.
   *
   * @return 3
   */
  public int third() {
    return 3;
  }

  /**
   * The fourth number.
   *
   * @return 4
   */
  public int fourth() {
    return 4;
  }

  /**
   * Whether two boxed numbers are equal.
   *
   * @param a one number
   * @param b the other
   * @return whether they are the same
   */
  public boolean same(Integer a, Integer b) {
    return a == b;
  }

  public String toString() {
    return "Legacy";
  }
}
