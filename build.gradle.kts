import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.gradle.process.internal.ExecException

plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

repositories {
    maven("https://repo.plasmoverse.com/releases")
}

val nativeOpusBundle by configurations.creating

val verifyNativeOpusBundle by tasks.registering {
    inputs.files(nativeOpusBundle)
    inputs.property("expectedSha256", "e4d67fb9aa3158ed5bd17536b78cea20f85862144e7c1cdb1d6f5972cf031c30")
    doLast {
        val files = inputs.files.files
        val expectedSha256 = inputs.properties["expectedSha256"] as String
        check(files.size == 1) { "Expected exactly one native Opus artifact, got ${files.size}" }
        val file = files.single()
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        check(actual == expectedSha256) {
            "Native Opus SHA-256 mismatch: expected=$expectedSha256 actual=$actual file=${file.name}"
        }
    }
}

dependencies {
    // JNI classes must retain their original package names: native symbols bind to them.
    compileOnly("com.plasmoverse:opus-jni-rust:1.0.4")
    nativeOpusBundle("com.plasmoverse:opus-jni-rust:1.0.4")
}

tasks.named<org.gradle.jvm.tasks.Jar>("shadowJar") {
    dependsOn(verifyNativeOpusBundle)
    // Add the native codec after Shadow's dependency relocation pipeline so JNI names stay intact.
    from({ nativeOpusBundle.map { zipTree(it) } }) {
        exclude("META-INF/MANIFEST.MF")
    }
}

// Which source a jar was built from. The version names the commit, but every build from a changed tree would carry the
// same "-dirty". The tree hash covers the uncommitted files too, so two different sources never look alike.
abstract class BuildIdentityTask : DefaultTask() {
    @get:Inject
    abstract val execution: ExecOperations

    @get:Inject
    abstract val layout: ProjectLayout

    @get:Input
    abstract val requireClean: Property<Boolean>

    @get:OutputDirectory
    abstract val folder: DirectoryProperty

    private fun git(index: File?, vararg arguments: String): String {
        val output = ByteArrayOutputStream()
        execution.exec {
            workingDir = layout.projectDirectory.asFile
            if (index != null) environment("GIT_INDEX_FILE", index.absolutePath)
            commandLine(listOf("git") + arguments)
            standardOutput = output
            errorOutput = ByteArrayOutputStream()
        }
        return output.toString(Charsets.UTF_8).trim()
    }

    @TaskAction
    fun write() {
        val index = File(temporaryDir, "index")
        index.delete()
        val identity = try {
            // A private index, so the one of the repository stays as it is.
            git(index, "read-tree", "HEAD")
            git(index, "add", "--all")
            val tree = git(index, "write-tree")
            val dirty = tree != git(null, "rev-parse", "HEAD^{tree}")
            check(!dirty || !requireClean.get()) { "The source tree has uncommitted changes, and -PrequireClean is set" }
            mapOf(
                "commit" to git(null, "rev-parse", "HEAD"),
                "tree" to tree,
                "dirty" to dirty.toString(),
                // The time of the commit, not of the build: the same source gives the same jar.
                "date" to git(null, "log", "-1", "--format=%cI"),
            )
        } catch (noRepository: ExecException) {
            check(!requireClean.get()) { "Not a git checkout, and -PrequireClean is set" }
            emptyMap()
        }
        folder.get().file("akashicvoicechat-build.properties").asFile
            .writeText(identity.entries.joinToString("") { "${it.key}=${it.value}\n" })
    }
}

val buildIdentity by tasks.registering(BuildIdentityTask::class) {
    requireClean = providers.gradleProperty("requireClean").map { it != "false" }.orElse(false)
    folder = layout.buildDirectory.dir("generated/build-identity")
    outputs.upToDateWhen { false }
}

// Shared wire/crypto source consumed by both the Forge mod and the platform modules.
sourceSets {
    main {
        java.srcDir("shared/client-protocol/src/main/java")
        resources.srcDir(buildIdentity)
    }
}

// Java 21 is the runtime of the TEOF modpack, whose loader refuses anything older, and of the Crucible servers.
// The convention's "modern" mode compiles with its newest JDK, so the release is pinned here: without it the jar
// would carry Java 25 classes, which no player could load. The decompiled Minecraft keeps its own Java 8 tasks.
val javaRelease = 21

listOf("compileJava", "compileInjectedTagsJava", "compileTestJava").forEach { name ->
    tasks.named<JavaCompile>(name) { options.release.set(javaRelease) }
}

// The sound library of the modpack, for the standalone programs in tools/qa: LWJGL 3 behind lwjgl3ify, in the versions
// that TEOF 7.9 ships. The development classes stay on LWJGL 2, which is what the mod is written against.
val packLwjgl by configurations.creating { isTransitive = false }
val packPatches by configurations.creating { isTransitive = false }

dependencies {
    val lwjgl = "3.4.3"
    val lwjgl3ify = "3.1.2"
    val system = System.getProperty("os.name").lowercase().let {
        if (it.startsWith("windows")) "windows" else if (it.startsWith("mac")) "macos" else "linux"
    }
    val natives = if (System.getProperty("os.arch") in listOf("aarch64", "arm64")) "$system-arm64" else system
    for (module in listOf("lwjgl", "lwjgl-openal")) {
        packLwjgl("org.lwjgl:$module:$lwjgl")
        packLwjgl("org.lwjgl:$module:$lwjgl:natives-$natives")
    }
    packLwjgl("com.github.GTNewHorizons:lwjgl3ify:$lwjgl3ify:dev")
    packPatches("com.github.GTNewHorizons:lwjgl3ify:$lwjgl3ify:forgePatches")
}

tasks.register("qaClasspath") {
    description = "Writes the class paths that tools/qa/run_mic_recovery_qa.py compiles and runs against."
    group = "verification"
    val paths = mapOf(
        "compile" to files(configurations.named("compileClasspath"), tasks.named("packagePatchedMc")),
        "lwjgl3" to files(packLwjgl, packPatches),
        "asm" to files(packPatches),
    )
    val folder = layout.buildDirectory.dir("qa")
    paths.values.forEach { inputs.files(it) }
    outputs.dir(folder)
    doLast {
        paths.forEach { (name, path) -> folder.get().file("$name-classpath.txt").asFile.writeText(path.asPath) }
    }
}
