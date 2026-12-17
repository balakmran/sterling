package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Reading class files, and the small files of rows that Sterling keeps beside them. */
class ClassFilesTest {
  @TempDir Path dir;

  @Test
  void aMissingDirectoryHasNoClassFiles() {
    assertThat(ClassFiles.stamps(dir.resolve("missing"))).isEmpty();
  }

  @Test
  void aClassFileIsStampedWithItsSizeAndTimeUnderItsRelativePath() throws IOException {
    Path classes = Files.createDirectories(dir.resolve("classes"));
    Instant time = Instant.parse("2020-01-02T03:04:05Z");
    Path nested = Files.createDirectories(classes.resolve("a/b"));
    write(nested.resolve("C.class"), "abc", time);
    write(classes.resolve("D.class"), "wxyz", time);
    // Neither a file of another kind nor a directory named like a class file is one.
    write(classes.resolve("notes.txt"), "text", time);
    Files.createDirectories(classes.resolve("e.class"));

    assertThat(ClassFiles.stamps(classes))
        .containsExactly(
            Map.entry("D.class", "4:2020-01-02T03:04:05Z"),
            Map.entry("a/b/C.class", "3:2020-01-02T03:04:05Z"));
  }

  @Test
  void aRelativePathUsesForwardSlashes() {
    Path base = dir.resolve("classes");

    assertThat(ClassFiles.relative(base, base.resolve("a").resolve("b").resolve("C.class")))
        .isEqualTo("a/b/C.class");
  }

  @Test
  void aFilesHashIsItsSha256InHexAndEmptyWhenItCantBeRead() throws IOException {
    Path file = Files.writeString(dir.resolve("a.txt"), "abc");

    assertThat(ClassFiles.hash(file))
        .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    assertThat(ClassFiles.hash(dir.resolve("missing.txt"))).isEmpty();
    assertThat(ClassFiles.hash(dir)).isEmpty();
  }

  @Test
  void rowsRoundTripSortedWithAKeyAndAValue() throws IOException {
    Path file = dir.resolve("deeper/rows.tsv");
    Map<String, String> rows = new TreeMap<>();
    rows.put("b", "2");
    rows.put("a", "1\t2");

    ClassFiles.writeMap(file, rows);

    assertThat(Files.readString(file)).isEqualTo("a\t1\t2\nb\t2\n");
    assertThat(ClassFiles.readMap(file))
        .containsExactly(Map.entry("a", "1\t2"), Map.entry("b", "2"));
  }

  @Test
  void aRowWithoutAKeyOrATabIsSkippedWhenRead() throws IOException {
    Path file =
        Files.writeString(
            dir.resolve("rows.tsv"), "no tab\n\t\tnokey\nk\t\nx\ty\n", StandardCharsets.UTF_8);

    assertThat(ClassFiles.readMap(file)).containsExactly(Map.entry("k", ""), Map.entry("x", "y"));
    assertThat(ClassFiles.readMap(dir.resolve("missing.tsv"))).isEmpty();
  }

  @Test
  void aClassFilesSourceIsNamedInItsPackageWhateverItHolds() throws IOException {
    Path classes =
        compile(
            "a/b/Wide.java",
            """
            package a.b;

            import java.io.Serializable;

            /** Interfaces, wide constants and members with attributes before the SourceFile. */
            public class Wide<T> implements Runnable, Serializable {
              static final long LONG = 1234567890123L;
              static final double DOUBLE = 1.5e300;
              static final float FLOAT = 2.5f;
              static final String TEXT = "text";
              int field;
              T value;

              @Override
              public void run() {
                System.out.println(LONG + DOUBLE + FLOAT + TEXT);
              }

              /** Nested, so the class has an InnerClasses attribute. */
              class Inner {}
            }
            """);

    assertThat(ClassFiles.sourcePath(classes.resolve("a/b/Wide.class"))).contains("a/b/Wide.java");
    assertThat(ClassFiles.sourcePath(classes.resolve("a/b/Wide$Inner.class")))
        .contains("a/b/Wide.java");
  }

  @Test
  void aClassInTheDefaultPackageNamesItsSourceAlone() throws IOException {
    Path classes = compile("Plain.java", "public class Plain {}");

    assertThat(ClassFiles.sourcePath(classes.resolve("Plain.class"))).contains("Plain.java");
  }

  @Test
  void aClassFileWithoutASourceFileNamesNoSource() throws IOException {
    Path classes = compile("Bare.java", "public class Bare {}", "-g:none");

    assertThat(ClassFiles.sourcePath(classes.resolve("Bare.class"))).isEmpty();
  }

  @Test
  void aClassFileThatCantBeReadNamesNoSource() throws IOException {
    Path truncated = Files.write(dir.resolve("T.class"), new byte[] {(byte) 0xCA, (byte) 0xFE});

    assertThat(ClassFiles.sourcePath(dir.resolve("missing.class"))).isEmpty();
    assertThat(ClassFiles.sourcePath(truncated)).isEmpty();
    assertThat(ClassFiles.sourcePath(new byte[0])).isEmpty();
  }

  @Test
  void aClassFileOfAnotherMagicOrWithAnUnknownConstantNamesNoSource() throws IOException {
    byte[] valid = TestClassFiles.classFile("p/A", "A.java");
    assertThat(ClassFiles.sourcePath(valid)).contains("p/A.java");

    byte[] magic = valid.clone();
    magic[0] = 0;
    assertThat(ClassFiles.sourcePath(magic)).isEmpty();

    // The first constant's tag, after the magic, version and count, is no tag the format has.
    byte[] tag = valid.clone();
    tag[10] = 99;
    assertThat(ClassFiles.sourcePath(tag)).isEmpty();
  }

  // Compiles one source with javac, as the JDK this test runs on, and returns the class directory.
  private Path compile(String file, String source, String... options) throws IOException {
    Path sources = Files.createDirectories(dir.resolve("sources"));
    Path classes = Files.createDirectories(dir.resolve("compiled"));
    Path path = sources.resolve(file);
    Files.createDirectories(path.getParent());
    Files.writeString(path, source);
    JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
    List<String> arguments = new ArrayList<>(List.of("-d", classes.toString()));
    arguments.addAll(List.of(options));
    arguments.add(path.toString());
    int status = javac.run(null, null, null, arguments.toArray(new String[0]));
    assertThat(status).isZero();
    return classes;
  }

  private static void write(Path file, String content, Instant time) throws IOException {
    Files.writeString(file, content);
    Files.setLastModifiedTime(file, FileTime.from(time));
  }
}
