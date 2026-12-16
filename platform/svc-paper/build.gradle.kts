dependencies {
    implementation(project(":bridge-core"))
    implementation(project(":client-protocol"))
    implementation(project(":agent-protocol"))
    compileOnly("io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT")
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.6.20")
    testImplementation("de.maxhenkel.voicechat:voicechat-api:2.6.20")
}

tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    for (module in listOf(":bridge-core", ":client-protocol", ":agent-protocol")) {
        val archive = project(module).tasks.named<Jar>("jar").flatMap { it.archiveFile }
        from(archive.map { zipTree(it) })
    }
}
