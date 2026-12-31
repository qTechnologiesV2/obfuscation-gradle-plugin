package dev.mdma.qprotect.obfuscation

import dev.mdma.qprotect.obfuscation.tasks.QProtectConvertConfigTask
import dev.mdma.qprotect.obfuscation.tasks.QProtectCopyConfigTask
import dev.mdma.qprotect.obfuscation.tasks.QProtectObfuscateTask
import dev.mdma.qprotect.obfuscation.tasks.QProtectRelocateTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.Delete
import java.io.File
import java.util.Properties
import java.util.jar.JarFile

class QProtect : Plugin<Project> {

    override fun apply(project: Project) {
        val extension = project.extensions.create("qprotect", QProtectExtension::class.java)

        project.afterEvaluate {
            addAnnotationDependency(project, determineAnnotationsVersion(project, extension))
        }

        val baseDir = project.layout.projectDirectory
        val tempDir = project.layout.buildDirectory.dir("qprotectTemp")
        val qprotectFile = extension.qprotectJarPath.map { baseDir.file(it) }
        val sourceConfig = extension.configPath.map { baseDir.file(it) }
        val jsonConfig = extension.configPath.map { path ->
            baseDir.file(if (path.endsWith(".toml", ignoreCase = true)) path.dropLast(5) + ".json" else path)
        }
        val copyLibrariesTask = project.tasks.register("qprotectCopyLibraries", QProtectRelocateTask::class.java) {
            relocations.set(extension.relocations)
            outputDirectory.set(tempDir)
        }

        val copyConfigTask = project.tasks.register("qprotectCopyConfig", QProtectCopyConfigTask::class.java) {
            configFile.set(jsonConfig)
            dependenciesPath.set(tempDir.map { it.asFile.absolutePath.replace("\\", "/") + "/" })
            outputConfigFile.set(tempDir.zip(jsonConfig) { dir, file -> dir.file(file.asFile.name) })
        }

        project.afterEvaluate {
            // Select configurations after the build script has set the extension. Gradle resolves
            // the file collections lazily and tracks their producer tasks as dependencies.
            copyLibrariesTask.configure {
                for (name in extension.configurations.get()) {
                    val configuration = project.configurations.findByName(name)
                    if (configuration == null) {
                        logger.warn("Configuration $name not found in project ${project.name}")
                    } else {
                        libraries.from(configuration)
                    }
                }
            }

            val suffix = sourceConfig.orNull?.asFile?.extension?.lowercase()
            if (suffix == "toml" || suffix == "json") {
                val convert = project.tasks.register("qprotectConvertConfig", QProtectConvertConfigTask::class.java) {
                    configFile.set(sourceConfig)
                    if (suffix == "toml") convertedConfigFile.set(jsonConfig)
                    qprotectJar.set(qprotectFile)
                    buildFiles.from(project.buildFile, project.rootProject.buildFile)
                    jvmArgs.set(extension.jvmArgs)
                }
                copyConfigTask.configure { dependsOn(convert) }
            }
        }

        project.tasks.register("obfuscate", QProtectObfuscateTask::class.java) {
            dependsOn(copyLibrariesTask, copyConfigTask)

            qprotectJar.set(qprotectFile)
            inputJar.set(extension.jarPath.map { baseDir.file(it) })
            configFile.set(copyConfigTask.flatMap { it.outputConfigFile })
            outputJar.set(extension.outputJarPath.map { baseDir.file(it) })
            jvmArgs.set(extension.jvmArgs)
        }

        val cleanqProtectTask = project.tasks.register("qprotectClean", Delete::class.java) {
            group = "qprotect"
            description = "Cleans qProtect temporary files"
            delete(tempDir)
        }

        project.tasks.named("clean") {
            dependsOn(cleanqProtectTask)
        }
    }

    private fun readVersionFromJar(jarFile: File): String? {
        return try {
            JarFile(jarFile).use { jar ->
                val entry = jar.getEntry("qprotect.properties")
                if (entry != null) {
                    jar.getInputStream(entry).use { inputStream ->
                        val properties = Properties()
                        properties.load(inputStream)
                        properties.getProperty("version")
                    }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            throw e
        }
    }

    private fun determineAnnotationsVersion(project: Project, extension: QProtectExtension): String {
        val forcedVersion = extension.forcedAnnotationsVersion.get()
        if (forcedVersion.isNotBlank()) {
            project.logger.info("Using forced qProtect annotations version: $forcedVersion")
            return forcedVersion
        }

        if (!extension.qprotectJarPath.isPresent) {
            project.logger.warn("qProtect JAR path not configured, using fallback annotations version")
            return extension.annotationsVersionFallback.get()
        }

        val qprotectJar = project.file(extension.qprotectJarPath.get())
        if (!qprotectJar.exists()) {
            project.logger.warn("qProtect JAR not found, using fallback annotations version")
            return extension.annotationsVersionFallback.get()
        }

        return try {
            readVersionFromJar(qprotectJar)?.takeIf { it.isNotBlank() } ?: run {
                project.logger.error("No version found in qProtect JAR, using fallback")
                extension.annotationsVersionFallback.get()
            }
        } catch (e: Exception) {
            project.logger.error("Could not read version from qProtect JAR: ${e.message}, using fallback")
            extension.annotationsVersionFallback.get()
        }
    }

    private fun addAnnotationDependency(project: Project, version: String) {
        project.logger.info("Adding qProtect API dependency... version: $version")
        project.repositories.maven {
            url = project.uri("https://nexus.qtechnologies.dev/repository/maven-public/")
        }
        project.dependencies.add(
            "compileOnly",
            "dev.mdma.qprotect:qprotect-api:$version"
        )
    }

}
