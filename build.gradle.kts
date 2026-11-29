plugins {
    java
}

group = "com.anarchypurge"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}

tasks.processResources {
    filteringCharset = "UTF-8"
}

// Zips the resource pack folder next to the plugin jar.
val packZip = tasks.register<Zip>("packZip") {
    from("resourcepack")
    archiveFileName.set("apcutscene-pack.zip")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.build { dependsOn(packZip) }
