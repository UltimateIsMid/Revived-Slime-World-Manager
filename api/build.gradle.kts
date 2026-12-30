plugins {
    `maven-publish`
}

base.archivesName.set("slimeworldmanager-api")

java {
    withSourcesJar()
    withJavadocJar()
}

dependencies {
    compileOnly("org.spigotmc:spigot-api:1.8.8-R0.1-SNAPSHOT") { isTransitive = false }
}

publishing {
    publications.create<MavenPublication>("api") {
        artifactId = "slimeworldmanager-api"
        from(components["java"])
    }
}
