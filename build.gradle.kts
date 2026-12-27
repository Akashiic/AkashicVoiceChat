import java.security.MessageDigest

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

// Shared wire/crypto source consumed by both the Forge mod and the platform modules.
sourceSets {
    main {
        java.srcDir("shared/client-protocol/src/main/java")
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
