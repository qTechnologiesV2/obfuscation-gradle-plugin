package dev.mdma.qprotect.obfuscation.tasks

import me.lucko.jarrelocator.JarRelocator
import me.lucko.jarrelocator.Relocation
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.GradleException
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class QProtectRelocateTask : DefaultTask() {

    @get:Input
    abstract val relocations: MapProperty<String, String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val libraries: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    init {
        group = "qprotect"
        description = "Relocates dependency packages for obfuscation"
    }

    @TaskAction
    fun relocateArtifacts() {
        val outputDir = outputDirectory.get().asFile
        outputDir.mkdirs()

        val relocationList = relocations.get().map { (key, value) ->
            Relocation(key, value)
        }

        var processed = 0
        for (file in libraries.files) {
            if (!file.isFile || !file.name.endsWith(".jar")) continue
            val target = outputDir.resolve(file.name)
            if (relocationList.isEmpty()) {
                file.copyTo(target, overwrite = true)
            } else {
                try {
                    JarRelocator(file, target, relocationList).run()
                } catch (e: Exception) {
                    throw GradleException("Failed to relocate ${file.name}: ${e.message}", e)
                }
            }
            processed++
        }
        logger.lifecycle("Processed $processed dependency jars")
    }
}
