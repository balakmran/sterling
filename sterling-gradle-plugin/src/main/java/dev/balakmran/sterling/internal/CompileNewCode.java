package dev.balakmran.sterling.internal;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Tells which compile findings are on code that changed since a git reference.
 *
 * <p>A finding is new when its line changed or is beside a deletion, or when a line its message
 * names as {@code (line 5)} did: NullAway reports a new field that nothing initializes at the old
 * constructor, and names the line the field's declaration starts on.
 *
 * <p>For a field, a method, an assignment or a return that NullAway names by one line, any line of
 * it counts: the one that changed may be an annotation above the name, or a {@code switch}'s last
 * branch.
 */
final class CompileNewCode {
  // Nine digits at most, so every match fits an int.
  private static final Pattern NAMED_LINE = Pattern.compile("\\(line (\\d{1,9})\\)");

  // NullAway's messages about a declaration or a whole statement, not an expression in one.
  private static final Pattern ON_DECLARATION =
      Pattern.compile(
          "@NonNull (static )?field .* not initialized"
              + "|assigning @Nullable expression to @NonNull field"
              + "|returning @Nullable expression from "
              + "|[Mm]ethod returns .*, but (superclass|overridden) method "
              + "|parameter .* is @NonNull, but parameter in "
              + "|Parameter has type .*, but overridden method ");

  private final ChangedLines.Result changed;
  private final Path projectDir;
  private final Function<String, @Nullable String> repositoryPath;

  /**
   * Creates the test for one module.
   *
   * @param changed the lines changed since the reference
   * @param projectDir the module's directory, which the findings' paths are relative to
   */
  CompileNewCode(ChangedLines.Result changed, File projectDir) {
    this.changed = changed;
    this.projectDir = projectDir.toPath();
    this.repositoryPath = RepositoryPaths.ofProject(changed.workTree(), projectDir);
  }

  /**
   * Whether a finding is on new code.
   *
   * @param finding a compile finding
   * @return true when it is, or when its file is outside the work tree, where nothing shows its age
   */
  boolean isNew(FileFinding finding) {
    String file = finding.file();
    if (file == null) {
      return true;
    }
    String path = repositoryPath.apply(file);
    if (path == null) {
      return true;
    }
    Integer own = finding.line();
    if (own != null && changed.touches(path, own, own)) {
      return true;
    }
    boolean nullAway = finding.tool().equals("NullAway");
    if (own != null
        && nullAway
        && ON_DECLARATION.matcher(finding.message()).lookingAt()
        && declarationTouched(file, path, own)) {
      return true;
    }
    Matcher named = NAMED_LINE.matcher(finding.message());
    while (named.find()) {
      int line = Integer.parseInt(named.group(1));
      if (nullAway ? declarationTouched(file, path, line) : changed.touches(path, line, line)) {
        return true;
      }
    }
    return false;
  }

  private boolean declarationTouched(String file, String path, int line) {
    // Only a changed file is read, so a project's many old findings cost nothing.
    if (!changed.touches(path)) {
      return false;
    }
    Path source = projectDir.resolve(file);
    try {
      return changed.touches(
          path, DeclarationLines.around(SourceLines.of(file, Files.readAllBytes(source)), line));
    } catch (NoSuchFileException e) {
      return changed.touches(path, line, line);
    } catch (IOException e) {
      throw FileErrors.of("Couldn't read " + source, e);
    }
  }
}
