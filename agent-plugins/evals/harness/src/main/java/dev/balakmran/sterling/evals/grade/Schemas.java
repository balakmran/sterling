package dev.balakmran.sterling.evals.grade;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.dialect.Dialects;
import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.Repo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Validates documents against the JSON Schemas Sterling publishes under {@code docs/schemas/}
 * (Draft 2020-12): what {@code stlInfo --json}, the findings file and the agent plugin's scripts
 * promise to print.
 *
 * <p>A schema may {@code $ref} another by its published URL, so all of them are registered under
 * their {@code $id} and none is fetched.
 */
public final class Schemas {
  /** The schema of {@code stlInfo --json}. */
  public static final String STL_INFO = "stl-info.v1.schema.json";

  /** The schema of the findings file. */
  public static final String FINDINGS = "findings.v1.schema.json";

  /** The schema of {@code Outcomes.java}'s {@code outcomes.json}. */
  public static final String OUTCOMES = "outcomes.v1.schema.json";

  /** The schema of {@code Scan.java}'s {@code cves.json}. */
  public static final String CVES = "cves.v1.schema.json";

  /** The schema of {@code Coverage.java}'s output. */
  public static final String COVERAGE = "coverage.v1.schema.json";

  private static final String BASE = "https://balakmran.github.io/sterling/schemas/";
  private static final Map<Path, Schemas> LOADED = new ConcurrentHashMap<>();

  private final Map<String, Schema> schemas = new ConcurrentHashMap<>();
  private final SchemaRegistry registry;
  private final Set<String> names;

  private Schemas(Path directory) {
    Map<String, String> sources = new LinkedHashMap<>();
    try (Stream<Path> files = Files.list(directory)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".schema.json")).sorted().toList()) {
        sources.put(BASE + file.getFileName(), Files.readString(file, StandardCharsets.UTF_8));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    names =
        sources.keySet().stream()
            .map(url -> url.substring(BASE.length()))
            .collect(Collectors.toSet());
    registry = SchemaRegistry.withDialect(Dialects.getDraft202012(), b -> b.schemas(sources));
  }

  /**
   * The schemas of a Sterling checkout. They are read once per checkout.
   *
   * @param repo the checkout
   * @return its schemas
   */
  public static Schemas of(Repo repo) {
    return LOADED.computeIfAbsent(repo.schemas().toAbsolutePath().normalize(), Schemas::new);
  }

  /**
   * What is wrong with a document by a schema.
   *
   * @param schema the schema's file name, such as {@link #STL_INFO}
   * @param json the document
   * @return one message per violation, one that says so when the text isn't JSON; empty when the
   *     document is valid
   * @throws IllegalArgumentException if there is no such schema
   */
  public List<String> errors(String schema, String json) {
    if (!names.contains(schema)) {
      // An unknown name would otherwise be fetched from the network.
      throw new IllegalArgumentException("No schema " + schema + " in the checkout.");
    }
    try {
      if (Json.tree(json).isMissingNode()) {
        return List.of("the document is empty");
      }
    } catch (IOException e) {
      // A truncated or garbled file is a violation of its schema, not a crash.
      return List.of(e.getMessage());
    }
    Schema compiled =
        schemas.computeIfAbsent(schema, name -> registry.getSchema(SchemaLocation.of(BASE + name)));
    return compiled.validate(json, InputFormat.JSON).stream().map(Object::toString).toList();
  }
}
