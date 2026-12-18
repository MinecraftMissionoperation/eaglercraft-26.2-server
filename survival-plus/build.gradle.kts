plugins {
    java
}

group = "local.server"
version = "1.0.0"

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.2.build.135-stable")
    // The exact NpcPlugin build the modded server runs (fetched by fetch_content.py).
    compileOnly(files("../modded/plugins/NpcPlugin-Paper-3.6.4-all.jar"))
    testImplementation("io.papermc.paper:paper-api:26.2.build.135-stable")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveFileName.set("SurvivalPlus.jar")
}

// This plugin is installed only by the disposable integration test runner.
val qa = sourceSets.create("qa") {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
}

tasks.register<Jar>("qaJar") {
    dependsOn(tasks.named(qa.classesTaskName))
    from(qa.output)
    archiveFileName.set("SurvivalPlusQA.jar")
}
