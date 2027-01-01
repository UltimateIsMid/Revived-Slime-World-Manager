import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    id("com.gradleup.shadow") version "9.6.1"
}

// Classes that need a newer Bukkit API than 1.8.8. They are only ever loaded on servers that have it.
val modern: SourceSet = sourceSets.create("modern")

configurations.named(modern.compileClasspathConfigurationName) {
    attributes.attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 17)
}

val spigot8 = "org.spigotmc:spigot-api:1.8.8-R0.1-SNAPSHOT"

dependencies {
    implementation(project(":api"))
    implementation("com.github.luben:zstd-jni:1.5.7-29")
    implementation("com.zaxxer:HikariCP:4.0.3")
    implementation("org.mariadb.jdbc:mariadb-java-client:2.7.12") { isTransitive = false }
    implementation("org.mongodb:mongodb-driver-sync:4.11.5")
    implementation("redis.clients:jedis:3.10.0")
    implementation("org.slf4j:slf4j-nop:1.7.36")
    implementation("org.ow2.asm:asm:9.8")
    implementation("org.bstats:bstats-bukkit:3.2.1")

    compileOnly(spigot8) { isTransitive = false }
    compileOnly(modern.output)
    "modernCompileOnly"("org.spigotmc:spigot-api:1.17.1-R0.1-SNAPSHOT") { isTransitive = false }

    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation(spigot8) { isTransitive = false }
    testRuntimeOnly("org.yaml:snakeyaml:1.15") // Included in every server, just like the other two
    testRuntimeOnly("com.google.guava:guava:17.0")
    testRuntimeOnly("commons-lang:commons-lang:2.6")
    testImplementation("com.github.fppt:jedis-mock:1.1.13") { exclude(group = "redis.clients") }
    testImplementation("de.bwaldvogel:mongo-java-server:1.47.0")
    testImplementation("org.lz4:lz4-java:1.8.0")
    testImplementation("ch.vorburger.mariaDB4j:mariaDB4j:3.3.1")
}

tasks.named<JavaCompile>("compileTestJava") {
    options.release.set(17)
}

configurations.matching { it.name.startsWith("test") && it.isCanBeResolved }.configureEach {
    attributes.attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 17)
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "1g"
}

tasks.processResources {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("plugin.yml") { expand("version" to version) }
}

tasks.named<ShadowJar>("shadowJar") {
    archiveBaseName.set("Revived-Slime-World-Manager")
    archiveClassifier.set("")
    from(modern.output)
    from(rootProject.file("LICENSE")) { into("META-INF") }

    val libs = "com.grinderwolf.swm.internal"
    relocate("com.zaxxer.hikari", "$libs.hikari")
    relocate("org.mariadb", "$libs.mariadb")
    relocate("com.mongodb", "$libs.mongodb")
    relocate("org.bson", "$libs.bson")
    relocate("redis.clients", "$libs.redis")
    relocate("org.apache.commons.pool2", "$libs.pool2")
    relocate("org.slf4j", "$libs.slf4j")
    relocate("com.google.gson", "$libs.gson")
    relocate("org.objectweb.asm", "$libs.asm")
    relocate("org.bstats", "$libs.bstats")
    // com.github.luben.zstd cannot be relocated, because its native library looks the classes up by name.

    mergeServiceFiles()
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    exclude("module-info.class", "META-INF/versions/**", "META-INF/maven/**", "META-INF/native-image/**")
}

tasks.jar { enabled = false }

tasks.assemble { dependsOn("shadowJar") }

// Runs the loader tests again with the finished jar, to notice when relocating breaks a database driver.
val shadedTest = tasks.register<Test>("shadedTest") {
    val bundled = listOf("HikariCP", "mariadb-java-client", "mongodb-driver", "bson", "jedis-3", "zstd-jni", "slf4j-nop")
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(tasks.named("shadowJar")) + sourceSets.test.get().output +
            configurations.testRuntimeClasspath.get().filter { file -> bundled.none { file.name.startsWith(it) } }
    useJUnitPlatform()
    filter { includeTestsMatching("*LoaderTest") }
    maxHeapSize = "1g"
}

tasks.check { dependsOn(shadedTest) }

tasks.register("printTestClasspath") {
    val path = sourceSets.test.get().runtimeClasspath
    doLast { println(path.asPath) }
}
