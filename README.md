# qProtect Gradle Plugin

A Gradle plugin for obfuscating compiled JAR files using qProtect and qProtect Lite.

## Prerequisites

- Java 8 or higher
- qProtect JAR file

## Installation

### 1. Configure Plugin Repository

Add the plugin repository to your `settings.gradle` (Groovy) or `settings.gradle.kts` (Kotlin):

**Kotlin DSL:**
```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://nexus.qtechnologies.dev/repository/maven-releases")
    }
}
```

**Groovy DSL:**
```groovy
pluginManagement {
    repositories {
        gradlePluginPortal()
        maven { url 'https://nexus.qtechnologies.dev/repository/maven-releases' }
    }
}
```

### 2. Apply the Plugin

Add the plugin to your `build.gradle` or `build.gradle.kts`:

**Kotlin DSL:**
```kotlin
plugins {
    id("java")
    id("dev.mdma.qprotect.obfuscation") version "2.1.0"
}
```

**Groovy DSL:**
```groovy
plugins {
    id 'java'
    id 'dev.mdma.qprotect.obfuscation' version '2.1.0'
}
```

## Configuration

Configure the obfuscation task in your build file:

**Kotlin DSL:**
```kotlin
qprotect {
    // Required: Path to the JAR file to obfuscate
    jarPath.set("build/libs/myapp.jar")

    // Required: Path for the obfuscated output JAR
    outputJarPath.set("build/libs/myapp-obfuscated.jar")

    // Required: Path to the qProtect JAR file (defaults to ~/qprotect.jar)
    qprotectJarPath.set("tools/qprotect.jar")

    // Required: Path to the qProtect JSON configuration file
    // (legacy .toml path is auto-converted on first run, see below)
    configPath.set("${project.rootDir}/obf-settings.json")

    // Optional: Package relocations (useful for resolving conflicts)
    relocations.set(mapOf(
        "org.bson" to "com.myapp.shaded.bson",
        "com.google.common" to "com.myapp.shaded.guava"
    ))

    // Optional: JVM arguments for the obfuscation process
    jvmArgs.set(listOf(
        "-Xmx2G",
        "-Xms512M"
    ))

    // Optional: Gradle configurations to process for dependencies
    configurations.set(setOf("compileClasspath", "runtimeClasspath"))
}
```

**Groovy DSL:**
```groovy
qprotect {
    jarPath = 'build/libs/myapp.jar'
    outputJarPath = 'build/libs/myapp-obfuscated.jar'
    qprotectJarPath = 'tools/qprotect.jar'
    configPath = "${project.rootDir}/obf-settings.json"

    relocations = [
            'org.bson': 'com.myapp.shaded.bson',
            'com.google.common': 'com.myapp.shaded.guava'
    ]

    jvmArgs = ['-Xmx2G', '-Xms512M']

    configurations = ['compileClasspath', 'runtimeClasspath']
}
```

## Configuration File

Newer qProtect versions use JSON configuration files. The plugin expands the
`${dependenciesPath}` placeholder in the config before obfuscation, same as
with legacy TOML configs.

### Legacy TOML auto-migration

If `configPath` ends in `.toml`, the first `obfuscate` (or
`qprotectCopyConfig`) run converts it automatically:

1. Runs `java -jar <qprotectJarPath> --convert-config <name>.toml --config-output <name>.json`
   (same file name, `.json` extension, same directory).
2. Rewrites the matching `configPath` value in your `build.gradle` /
   `build.gradle.kts` to the new `.json` path.
3. Deletes the old `.toml` file.

If no matching `configPath` line is found in the build file, the build fails
and the `.toml` file is kept — update `configPath` to the `.json` file
manually, then delete the `.toml`.

If `configPath` already points to a `.json` file,
`java -jar <qprotectJarPath> --update-config <file>` runs in place on every
`obfuscate`/`qprotectCopyConfig` run, before the config is copied/expanded.
No build file rewrite happens in this case.

## Usage

### Running Obfuscation

Run the obfuscation task:

```bash
./gradlew obfuscate
```

### Auto-run After Build

Make obfuscation run automatically after building:

**Kotlin DSL:**
```kotlin
tasks.named("build") {
    finalizedBy("obfuscate")
}
```

**Groovy DSL:**
```groovy
tasks.named('build') {
    finalizedBy 'obfuscate'
}
```

## Available Tasks

| Task                     | Description                                      |
|--------------------------|--------------------------------------------------|
| `obfuscate`              | Main task: runs full obfuscation process         |
| `qprotectCopyLibraries`  | Copies and relocates library dependencies        |
| `qprotectCopyConfig`     | Copies and expands obfuscation configuration     |
| `qprotectConvertConfig`  | TOML → JSON config migration (`.toml` only), or `--update-config` on existing JSON config (registered when `configPath` ends in `.toml` or `.json`) |
| `qprotectClean`          | Cleans qProtect temporary files                  |

## Configuration Options

| Property                     | Type                  | Required | Default                              | Description                                          |
|------------------------------|-----------------------|----------|--------------------------------------|------------------------------------------------------|
| `jarPath`                    | `String`              | Yes      | -                                    | Path to the input JAR file to obfuscate              |
| `outputJarPath`              | `String`              | Yes      | -                                    | Path where the obfuscated JAR will be saved          |
| `qprotectJarPath`            | `String`              | No       | `~/qprotect.jar`                     | Path to the qProtect executable JAR                  |
| `configPath`                 | `String`              | Yes      | -                                    | Path to the qProtect JSON configuration file (legacy `.toml` auto-converted on first run) |
| `forcedAnnotationsVersion`   | `String`              | No       | ``                                   | Forced version for qProtect annotations dependency   |
| `annotationsVersionFallback` | `String`              | No       | `2.0.0`                        | Fallback version for qProtect annotations dependency |
| `relocations`                | `Map<String, String>` | No       | `emptyMap()`                         | Package relocation mappings to resolve conflicts     |
| `jvmArgs`                    | `List<String>`        | No       | `emptyList()`                        | JVM arguments for the obfuscation process            |
| `configurations`             | `Set<String>`         | No       | `compileClasspath, runtimeClasspath` | Gradle configurations to process for dependencies    |

### Build Lifecycle Integration

The plugin integrates with Gradle's build lifecycle:
- `obfuscate` automatically depends on `jar` task (if configured)
- `clean` automatically runs `qprotectClean`
- Incremental builds and caching supported