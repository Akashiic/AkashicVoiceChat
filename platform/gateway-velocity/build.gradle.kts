dependencies {
    api(project(":addon-api"))
    implementation(project(":bridge-core"))
    implementation(project(":client-protocol"))
    implementation(project(":agent-protocol"))
    compileOnly("com.velocitypowered:velocity-api:4.0.0")
    testImplementation("com.velocitypowered:velocity-api:4.0.0")
    annotationProcessor("com.velocitypowered:velocity-api:4.0.0")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.compilerArgs.add("-Xlint:-processing")
}

tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    for (module in listOf(":addon-api", ":bridge-core", ":client-protocol", ":agent-protocol")) {
        val archive = project(module).tasks.named<Jar>("jar").flatMap { it.archiveFile }
        from(archive.map { zipTree(it) })
    }
}
