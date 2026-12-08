import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

fun parseAppVersionMap(versionJsonText: String, channelOverride: String?): Map<String, Any> {
    @Suppress("UNCHECKED_CAST")
    val json = JsonSlurper().parseText(versionJsonText) as Map<String, Any>
    val requested = (channelOverride?.takeIf { it.isNotBlank() }
        ?: (json["activeChannel"] as? String)
        ?: "stable").lowercase()
    @Suppress("UNCHECKED_CAST")
    val channelObj = (json[requested] as? Map<String, Any>)
        ?: throw GradleException("Channel '$requested' not found in version.json")

    return mapOf(
        "appId" to ((json["appId"] as? String) ?: "com.nexo.officeai"),
        "channel" to requested,
        "versionName" to (channelObj["versionName"] as String),
        "versionCode" to (channelObj["versionCode"] as Number).toInt(),
        "minSupportedVersionCode" to (channelObj["minSupportedVersionCode"] as Number).toInt(),
        "tag" to (channelObj["tag"] as String),
        "releaseNotes" to ((channelObj["releaseNotes"] as? String).orEmpty()),
    )
}

fun loadAppVersionMap(rootDir: File, channelOverride: String?): Map<String, Any> {
    val versionFile = File(rootDir, "version.json")
    if (!versionFile.exists()) {
        throw GradleException("Missing version.json at ${versionFile.absolutePath}")
    }
    return parseAppVersionMap(versionFile.readText(Charsets.UTF_8), channelOverride)
}

extensions.extraProperties["loadAppVersionMap"] = { root: File, ch: String? ->
    loadAppVersionMap(root, ch)
}
extensions.extraProperties["parseAppVersionMap"] = { jsonText: String, ch: String? ->
    parseAppVersionMap(jsonText, ch)
}

abstract class ValidateVersionHistoryTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val versionJsonFile: RegularFileProperty

    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val guardScriptFile: RegularFileProperty

    @get:Input
    abstract val repoRootPath: Property<String>

    @get:Input
    abstract val strictGit: Property<Boolean>

    @get:Input
    @get:Optional
    abstract val verifyTag: Property<String>

    @TaskAction
    fun validate() {
        val versionFile = versionJsonFile.get().asFile
        if (!versionFile.exists()) {
            throw GradleException("version.json does not exist at project root.")
        }
        @Suppress("UNCHECKED_CAST")
        val json = JsonSlurper().parse(versionFile) as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val history = (json["history"] as? List<Map<String, Any>>) ?: emptyList()
        if (history.isEmpty()) {
            throw GradleException("version.json history cannot be empty.")
        }

        val seenCodes = mutableMapOf<Int, String>()
        var maxCode = 0
        history.forEach { entry ->
            val ch = entry["channel"]?.toString().orEmpty()
            val vName = entry["versionName"]?.toString().orEmpty()
            val vCode = (entry["versionCode"] as? Number)?.toInt()
                ?: throw GradleException("Invalid versionCode in history entry $entry")
            val ident = "$ch:$vName"
            val prev = seenCodes[vCode]
            if (prev != null && prev != ident) {
                throw GradleException("Duplicate versionCode $vCode used by '$prev' and '$ident'")
            }
            seenCodes[vCode] = ident
            if (vCode > maxCode) maxCode = vCode
        }

        val nextCode = (json["nextVersionCode"] as? Number)?.toInt() ?: 0
        if (nextCode <= maxCode) {
            throw GradleException("nextVersionCode ($nextCode) must be > max historical versionCode ($maxCode)")
        }

        val script = guardScriptFile.orNull?.asFile
        val rootDirFile = File(repoRootPath.get())
        if (script != null && script.exists()) {
            val cmd = mutableListOf("python3", script.absolutePath, "--repo-root", rootDirFile.absolutePath)
            if (strictGit.getOrElse(false)) cmd.add("--strict-git")
            val tagArg = verifyTag.orNull
            if (!tagArg.isNullOrBlank()) {
                cmd.add("--verify-tag")
                cmd.add(tagArg)
            }
            val proc = ProcessBuilder(cmd)
                .directory(rootDirFile)
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            val exitCode = proc.waitFor()
            logger.lifecycle(output.trim())
            if (exitCode != 0) {
                throw GradleException("Version history validation failed (exit $exitCode):\n$output")
            }
        }
    }
}

abstract class RunGuardPythonTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scriptFile: RegularFileProperty

    @get:Input
    abstract val repoRootPath: Property<String>

    @get:Input
    abstract val extraArg: Property<String>

    @TaskAction
    fun runScript() {
        val script = scriptFile.get().asFile
        val rootDirFile = File(repoRootPath.get())
        val cmd = listOf("python3", script.absolutePath, "--repo-root", rootDirFile.absolutePath, extraArg.get())
        val proc = ProcessBuilder(cmd)
            .directory(rootDirFile)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        logger.lifecycle(output.trim())
        if (exitCode != 0) {
            throw GradleException("Guard script failed (exit $exitCode):\n$output")
        }
    }
}

val strictGitProp = providers.gradleProperty("strictGit").map { it.toBoolean() }.orElse(false)
val verifyTagProp = providers.gradleProperty("verifyTag")

tasks.register<ValidateVersionHistoryTask>("validateVersionHistory") {
    group = "verification"
    description = "Validate version.json integrity, monotonic versionCode, and Git release tag history."
    versionJsonFile.set(rootProject.layout.projectDirectory.file("version.json"))
    guardScriptFile.set(rootProject.layout.projectDirectory.file("scripts/ci/version_guard.py"))
    repoRootPath.set(rootDir.absolutePath)
    strictGit.set(strictGitProp)
    verifyTag.set(verifyTagProp)
}

tasks.register<RunGuardPythonTask>("generateChangelog") {
    group = "documentation"
    description = "Regenerate CHANGELOG.md from version.json with separated Stable and Beta channels."
    scriptFile.set(rootProject.layout.projectDirectory.file("scripts/ci/version_guard.py"))
    repoRootPath.set(rootDir.absolutePath)
    extraArg.set("--generate-changelog")
}

tasks.register<RunGuardPythonTask>("validateWorkflowLifecycle") {
    group = "verification"
    description = "Validate .github/workflows/ against workflow-versions.json lifecycle rules."
    scriptFile.set(rootProject.layout.projectDirectory.file("scripts/ci/workflow_guard.py"))
    repoRootPath.set(rootDir.absolutePath)
    extraArg.set("validate")
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn("validateVersionHistory")
}
