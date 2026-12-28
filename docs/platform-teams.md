# Sterling for platform teams

If you look after the build of many Java services, you can put Sterling in one
company plugin. Each service then applies your plugin, and you choose the
settings and decide when everyone upgrades.

It replaces the quality conventions you would otherwise maintain yourself:

- **Tool versions.** Each Sterling release pins versions of five tools that were
  [tested together](compatibility.md). You bump one number instead of tracking
  each tool.
- **Predictable upgrades.** A new tool version that can fail a build ships only
  in a [minor release](tools.md#what-an-upgrade-can-change), and the [upgrade
  notes](upgrading.md) say what it may report.
- **Gradle features.** It's tested with the configuration cache, and with
  [Isolated Projects](compatibility.md#gradle-and-java).
- **A way out.** [Sterling in plain Gradle](plain-gradle.md) has the build
  scripts to go back to.

For a single repository with several modules, you don't need to publish anything.
Use an included build, as in [Multi-module
builds](adopting.md#multi-module-builds).

## Write the company plugin

The plugin is a small Gradle project in a repository of its own. Its name is
part of the published coordinates, so set it instead of relying on the
directory's name:

```kotlin
// settings.gradle.kts
rootProject.name = "java-conventions"
```

```kotlin
// build.gradle.kts
plugins {
    `kotlin-dsl`
    `maven-publish`
}

group = "com.example.gradle"
version = "1.0.0"

repositories { gradlePluginPortal() }

// Loads in any service whose Gradle runs on JDK 21 or later, as Sterling needs.
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

dependencies {
    implementation("dev.balakmran.sterling:sterling-gradle-plugin:<version>")
}

publishing {
    repositories { maven { url = uri("https://repo.example.com/gradle-plugins") } }
}
```

The script's file name, without `.gradle.kts`, becomes the plugin's ID:

```kotlin
// src/main/kotlin/com.example.java-conventions.gradle.kts
plugins {
    java
    id("dev.balakmran.sterling")
}

sterling {
    errorProne {
        disable("UnusedVariable")
        error("JavaUtilDate")
    }
    coverage { instruction = 70 }
}
```

Keep this block short. A value you set here applies in every profile, so with
`instruction = 70` a service on `STRICT` also gets 70, not 95.

Don't set `profile` here. A profile set in a plugin overrides the
`sterling.profile` property, and services and CI could no longer choose one from
`gradle.properties` or the command line (see [Where a value comes
from](configuration.md#where-a-value-comes-from)).

Run `./gradlew publish` to release it. If your repository needs credentials, add
them to the `maven { }` block.

## Use it in a service

A service needs your repository and the Plugin Portal, or a mirror of it, because
your plugin depends on Sterling:

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        maven { url = uri("https://repo.example.com/gradle-plugins") }
        gradlePluginPortal()
    }
}
```

```kotlin
// build.gradle.kts
plugins { id("com.example.java-conventions") version "1.0.0" }

repositories { mavenCentral() }
```

In a service with several modules, give the version once in the root build script,
with `apply false`. The modules then apply the plugin without a version.

The service can still change any setting in its own `sterling { }` block, which
runs after yours:

```kotlin
sterling { coverage { instruction = 60 } }
```

`./gradlew stlInfo` shows the result. For a script, `./gradlew -q stlInfo --json`
prints [the same as JSON](configuration.md#reading-the-configuration-as-json),
including the Sterling version and the profile. Run it in each repository to see
which services have moved and what they changed.

## Settings a service can't change

To hold a setting at your value, lock it with Gradle's `disallowChanges()`. This
keeps NullAway on, which takes two locks because NullAway runs inside Error
Prone:

```kotlin
sterling {
    errorProne {
        enabled = true
        enabled.disallowChanges()
    }
    nullAway {
        enabled = true
        enabled.disallowChanges()
    }
}
```

A service that sets either one then fails at configuration, with "The value for
extension 'sterling' property 'nullAway.enabled' cannot be changed any further."

This stops accidental changes, not determined ones: a service can still
configure a tool [directly](configuration.md#configuring-the-tools-directly), or
stop applying your plugin. Lock few settings, because each one is a request to
your team when a service needs an exception.

## Roll it out

1. **See what it would find.** Run the [trial](trial.md) in a few services. It
   changes nothing, and its counts tell you which settings to start with.
2. **Start without blocking anyone.** Put `sterling.profile=lenient` in the
   `gradle.properties` of a service that isn't ready. Error Prone and NullAway
   findings are reported as warnings, SpotBugs and coverage are off, and `build`
   doesn't run the gate.
3. **Move each service to `STANDARD` when it's ready.** Follow [Adopting
   Sterling](adopting.md) for the first reformat and the first findings. For
   services with low coverage, [check new code
   only](ci.md#checking-only-what-a-pull-request-changes).

If the services already apply Spotless, SpotBugs, or NullAway, or your current
convention plugin does, see [Migrating](migrating.md) for the lines to remove.

## Upgrade every service

Bump Sterling in the company plugin, and try the result before you publish it.
From a service, with your plugin's repository checked out next to it:

```bash
./gradlew --include-build ../java-conventions build
```

This uses your local copy instead of the published version, without a change to
the service. Try it on a few services that differ, then publish.

Give your plugin a new minor version when Sterling has one, so that a service
knows the upgrade can add findings. Each service then upgrades in a pull request
of its own, and one that isn't ready stays on the previous version without
holding up the others.

## If you leave

Services name your plugin, not Sterling, so you can replace what's inside it.
Copy the scripts from [Sterling in plain Gradle](plain-gradle.md) into the
company plugin and drop the dependency. Services that have their own
`sterling { }` block or run `stl*` tasks need an edit, which is one more reason
to keep shared settings in the plugin.
