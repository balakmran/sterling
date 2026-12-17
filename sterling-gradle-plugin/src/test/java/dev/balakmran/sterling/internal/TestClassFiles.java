package dev.balakmran.sterling.internal;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Class files for tests that read what a compilation wrote. */
final class TestClassFiles {
  private TestClassFiles() {}

  /** The smallest class file javac could write: a class and its SourceFile attribute. */
  static byte[] classFile(String className, String sourceFile) {
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      out.writeInt(0xCAFEBABE);
      out.writeShort(0);
      out.writeShort(65);
      out.writeShort(7);
      out.writeByte(1);
      out.writeUTF(className);
      out.writeByte(7);
      out.writeShort(1);
      out.writeByte(1);
      out.writeUTF("java/lang/Object");
      out.writeByte(7);
      out.writeShort(3);
      out.writeByte(1);
      out.writeUTF("SourceFile");
      out.writeByte(1);
      out.writeUTF(sourceFile);
      out.writeShort(0x0020);
      out.writeShort(2);
      out.writeShort(4);
      out.writeShort(0);
      out.writeShort(0);
      out.writeShort(0);
      out.writeShort(1);
      out.writeShort(5);
      out.writeInt(2);
      out.writeShort(6);
      out.flush();
      return bytes.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
