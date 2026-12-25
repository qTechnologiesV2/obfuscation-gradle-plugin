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

        val tempDir = project.layout.buildDirectory.dir("qprotectTemp")
        val copyLibrariesTask = project.tasks.register("qprotectCopyLibraries", QProtectRelocateTask::class.java) {
            relocations.set(extension.relocations)
            configurations.set(extension.configurations)
            outputDirectory.set(tempDir)
        }

        val copyConfigTask = project.tasks.register("qprotectCopyConfig", QProtectCopyConfigTask::class.java) {
            configFile.set(project.layout.file(extension.configPath.map { jsonConfigFile(project.file(it)) }))
            dependenciesPath.set(tempDir.map { it.asFile.absolutePath.replace("\\", "/") + "/" })
            outputConfigFile.set(extension.configPath.flatMap { configPath ->
                val fileName = jsonConfigName(project.file(configPath).name)
                tempDir.map { it.file(fileName) }
            })
        }

        project.afterEvaluate {
            registerConvertConfigTaskIfNeeded(project, extension, copyConfigTask)
        }

        project.tasks.register("obfuscate", QProtectObfuscateTask::class.java) {
            dependsOn(copyLibrariesTask, copyConfigTask)

            qprotectJar.set(project.layout.file(extension.qprotectJarPath.map { project.file(it) }))
            inputJar.set(project.layout.file(extension.jarPath.map { project.file(it) }))
            configFile.set(copyConfigTask.flatMap { it.outputConfigFile })
            outputJar.set(project.layout.file(extension.outputJarPath.map { project.file(it) }))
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

    private fun isTomlConfig(file: File): Boolean =
        file.name.endsWith(".toml", ignoreCase = true)

    private fun isJsonConfig(file: File): Boolean =
        file.name.endsWith(".json", ignoreCase = true)

    private fun jsonConfigName(fileName: String): String =
        if (fileName.endsWith(".toml", ignoreCase = true)) {
            fileName.dropLast(".toml".length) + ".json"
        } else {
            fileName
        }

    private fun jsonConfigFile(file: File): File =
        if (isTomlConfig(file)) {
            File(file.parentFile, jsonConfigName(file.name))
        } else {
            file
        }

    private fun registerConvertConfigTaskIfNeeded(
        project: Project,
        extension: QProtectExtension,
        copyConfigTask: org.gradle.api.tasks.TaskProvider<QProtectCopyConfigTask>
    ) {
        if (!extension.configPath.isPresent) return

        val sourceConfigFile = project.file(extension.configPath.get())
        val isToml = isTomlConfig(sourceConfigFile)
        if (!isToml && !isJsonConfig(sourceConfigFile)) return

        val convertConfigTask = project.tasks.register(
            "qprotectConvertConfig",
            QProtectConvertConfigTask::class.java
        ) {
            configFile.set(project.layout.file(extension.configPath.map { project.file(it) }))
            if (isToml) {
                convertedConfigFile.set(
                    project.layout.file(extension.configPath.map { jsonConfigFile(project.file(it)) })
                )
            }
            qprotectJar.set(project.layout.file(extension.qprotectJarPath.map { project.file(it) }))
            buildFiles.from(project.buildFile, project.rootProject.buildFile)
            jvmArgs.set(extension.jvmArgs)
        }

        copyConfigTask.configure { dependsOn(convertConfigTask) }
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
