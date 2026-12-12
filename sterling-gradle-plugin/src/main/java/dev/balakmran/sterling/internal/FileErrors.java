package dev.balakmran.sterling.internal;

import java.io.IOException;
import java.io.UncheckedIOException;

/** The errors Sterling fails with when it can't read or write a file. */
public final class FileErrors {
  private FileErrors() {}

  /**
   * An error that says what failed and why.
   *
   * <p>The reason is in the message because Gradle prints only a task failure's own message, not
   * its cause's. Java's message alone may not name the file: for one that isn't UTF-8, it's {@code
   * Input length = 1}.
   *
   * @param failure what failed, naming the file, such as {@code Couldn't read build/list.txt}
   * @param cause why
   * @return the error, to be thrown
   */
  public static UncheckedIOException of(String failure, IOException cause) {
    return new UncheckedIOException(failure + ": " + cause, cause);
  }
}
