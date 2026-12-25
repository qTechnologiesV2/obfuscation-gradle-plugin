package dev.mdma.qprotect.obfuscation.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations
import javax.inject.Inject

abstract class QProtectConvertConfigTask @Inject constructor(
    private val execOperations: ExecOperations
) : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val configFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val qprotectJar: RegularFileProperty

    @get:OutputFile
    @get:Optional
    abstract val convertedConfigFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildFiles: ConfigurableFileCollection

    @get:Input
    @get:Optional
    abstract val jvmArgs: ListProperty<String>

    init {
        group = "qprotect"
        description = "Converts legacy TOML qProtect configuration to JSON and updates configPath, or updates existing JSON configuration"
    }

    @TaskAction
    fun convertConfig() {
        val input = configFile.get().asFile
        val qprotect = qprotectJar.get().asFile

        val isToml = input.name.endsWith(".toml", ignoreCase = true)
        val isJson = input.name.endsWith(".json", ignoreCase = true)
        if (!isToml && !isJson) {
            logger.info("Skipping qProtect config conversion/update, not a TOML or JSON config: ${input.absolutePath}")
            return
        }
        if (!qprotect.exists()) {
            throw GradleException("QProtect jar not found at: ${qprotect.absolutePath}")
        }
        if (!input.exists()) {
            throw GradleException("Config file not found at: ${input.absolutePath}")
        }

        if (isJson) {
            executeQProtect(qprotect, listOf("--update-config", input.absolutePath), "config update")
            logger.lifecycle("Updated qProtect config: ${input.absolutePath}")
            return
        }

        val output = convertedConfigFile.get().asFile
        output.parentFile.mkdirs()

        executeQProtect(
            qprotect,
            listOf("--convert-config", input.absolutePath, "--config-output", output.absolutePath),
            "config conversion"
        )
        if (!output.exists()) {
            throw GradleException("qProtect config conversion did not produce expected output: ${output.absolutePath}")
        }

        val updatedBuildFile = rewriteBuildFile(input.name, output.name)
            ?: throw GradleException(
                "Converted ${input.name} to ${output.name}, but could not update configPath in any build file " +
                    "(${buildFiles.files.joinToString(", ") { it.absolutePath }}). " +
                    "Kept ${input.absolutePath}; update configPath from ${input.name} to ${output.name} manually."
            )

        if (!input.delete()) {
            throw GradleException(
                "Converted ${input.name} to ${output.name} and updated ${updatedBuildFile.absolutePath}, " +
                    "but could not delete old TOML config: ${input.absolutePath}"
            )
        }

        logger.lifecycle("Converted qProtect config: ${input.absolutePath} -> ${output.absolutePath}")
        logger.lifecycle("Updated configPath in: ${updatedBuildFile.absolutePath}")
        logger.lifecycle("Deleted old TOML config: ${input.absolutePath}")
    }

    private fun executeQProtect(qprotect: java.io.File, args: List<String>, action: String) {
        val commandLineArgs = mutableListOf("java")
        val extraJvmArgs = jvmArgs.get()
        if (extraJvmArgs.isNotEmpty()) {
            commandLineArgs.addAll(extraJvmArgs)
            logger.info("Using JVM args: ${extraJvmArgs.joinToString(" ")}")
        }
        commandLineArgs.addAll(listOf("-jar", qprotect.absolutePath) + args)

        logger.info("Executing: ${commandLineArgs.joinToString(" ")}")

        val result = execOperations.exec {
            commandLine(commandLineArgs)
            isIgnoreExitValue = false
        }

        if (result.exitValue != 0) {
            throw GradleException("qProtect $action failed with exit code: ${result.exitValue}")
        }
    }

    private fun rewriteBuildFile(oldName: String, newName: String): java.io.File? {
        val candidates = buildFiles.files.distinctBy { it.canonicalPath }
        for (candidate in candidates) {
            if (!candidate.isFile) continue
            val updated = updatedContent(candidate.readText(), oldName, newName) ?: continue
            candidate.writeText(updated)
            return candidate
        }
        return null
    }

    internal companion object {
        fun updatedContent(content: String, oldName: String, newName: String): String? {
            val lines = content.split("\n")

            fun transform(
                predicate: (String) -> Boolean,
                replacement: (String) -> String
            ): String? {
                if (lines.none(predicate)) return null
                return lines.joinToString("\n") { line -> if (predicate(line)) replacement(line) else line }
            }

            return transform(
                { it.contains("configPath") && it.contains(oldName) },
                { it.replace(oldName, newName) }
            ) ?: transform(
                { it.contains(oldName) },
                { it.replace(oldName, newName) }
            ) ?: transform(
                { it.contains("configPath") && it.contains(".toml", ignoreCase = true) },
                { Regex("\\.toml", RegexOption.IGNORE_CASE).replace(it, ".json") }
            )
        }
    }
}
