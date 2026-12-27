# Trying Sterling

See what Sterling finds in your code before you add it. This script applies
Sterling to a single Gradle run and prints a summary. Your sources and build
files stay as they are.

## Run the trial

From the root of your project:

```bash
curl -O https://balakmran.github.io/sterling/sterling-trial.init.gradle
./gradlew -q --init-script sterling-trial.init.gradle stlTrial
```

Then delete the script. Your build needs Gradle 9.0 or later, running on JDK 21
or later. A project that targets Java 17 works too: the trial compiles it with
the JDK that runs Gradle and keeps the bytecode at 17.

The run compiles your code and runs every test, so it takes about as long as a
clean build, plus the first download of the tools. Add `-x test` to skip the
tests, and the same for any other test task, such as `-x integrationTest`. With
no tests, the summary leaves coverage out.

## What it prints

This is the main part for Spring PetClinic, with long lines shortened:

```text
  Error Prone  25 findings: JavaTimeDefaultTimeZone 16, EmptyBlockTag 4, ...
  NullAway     8 findings, with every package treated as @NullMarked
  SpotBugs     0 findings
  Formatting   46 of 50 files would be reformatted (Google style)
  Coverage     86.7% of instructions, 82.0% of branches

  Some of them:
    src/main/.../Owner.java:138 [NullAway] returning @Nullable ...
    src/main/.../OwnerRepository.java:60 [MissingOverride] findById ...
```

- **Error Prone and SpotBugs** count what the default `STANDARD` profile would
  report. Many Error Prone findings are warnings, which don't fail the build on
  `STANDARD`.
- **NullAway** normally checks only packages marked `@NullMarked`. The trial
  treats every package as marked, which shows what marking them all would report.
  You'd [mark packages a few at a
  time](adopting.md#a-path-for-an-existing-codebase).
- **Formatting** compares your code with google-java-format, or its 4-space
  [AOSP style](adopting.md#aosp-style) if that's how most of your files are
  indented.
- **Coverage** adds up all modules, counting only the tests in each module
  itself. `STANDARD` asks for 80% of instructions and 70% of branches per
  module, or you can [check new code only](coverage.md#new-code-coverage).

The summary ends with the path of each module's [findings
file](tools.md#the-findings-file), which lists every finding with its file and
line.

## What it changes

Findings and failing tests don't fail the run. It writes only to Gradle's own
caches and each module's `build` directory, which the next normal build
overwrites as needed. `./gradlew clean` removes the reports.

## Modules with their own setup

The summary's notes name each module that the trial skips or checks only in
part:

- A module that applies the full `com.github.spotbugs` plugin is skipped. See
  [Migrating](migrating.md#what-to-remove).
- A module that formats Java with its own Spotless setup is checked for
  everything except formatting.
- A module with the Kotlin plugin is checked for its Java sources only.

If a module already uses Error Prone, NullAway, or JaCoCo, as with [Spring's
NullAway setup](migrating.md#from-springs-nullaway-snippet), the trial turns
every Error Prone check on for this run and reports instead of failing.

## If the trial fails

- **"The plugin is already on the classpath with an unknown version".** A module
  gives a version for a plugin that Sterling also uses, such as Spotless or
  SpotBugs, in its own `plugins` block. The trial can't run on that build as it
  is. Declaring the plugin once in the root build script, with `apply false`,
  and leaving the version out of the modules avoids it.
- **"Dependency verification failed".** Your build checks its dependencies
  against `gradle/verification-metadata.xml`, which doesn't list Sterling's.
  Adding Sterling needs those entries too.
- **"Sterling requires Gradle to run on JDK 21+".** See
  [Troubleshooting](troubleshooting.md#the-gradle-daemon-runs-on-a-jdk-below-21).

## Next steps

[Install Sterling](installation.md), or follow [Adopting
Sterling](adopting.md), which adds it to an existing codebase one pull request at
a time.
