plugins {
    kotlin("jvm") version "2.3.21"
}

group = "dev.rosegold"
version = "0.1.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    val paperApi = "io.papermc.paper:paper-api:26.1.2.build.60-stable"
    compileOnly(paperApi)
    testImplementation(paperApi)
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    val pluginVersion = project.version.toString()
    inputs.property("version", pluginVersion)
    filesMatching("plugin.yml") {
        expand("version" to pluginVersion)
    }
}

tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.map { runtime -> runtime.map { zipTree(it) } })
}

tasks.test {
    useJUnitPlatform()
}

tasks.register<Sync>("stageServerPlugins") {
    description = "Stage the CivMocks plugin jar."
    from(tasks.jar.flatMap { it.archiveFile })
    into(layout.buildDirectory.dir("server-plugins"))
}
