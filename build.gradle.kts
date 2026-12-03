import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("fabric-loom")
    kotlin("jvm")
}

val modVersion = property("mod_version") as String
val minecraftVersion = property("minecraft_version") as String
val cobblemonVersion = property("cobblemon_version") as String
val loaderVersion = property("loader_version") as String
val fabricKotlinVersion = property("fabric_kotlin_version") as String

version = "$modVersion+mc$minecraftVersion"
group = property("maven_group") as String

base {
    archivesName.set(property("mod_id") as String)
}

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") { name = "Fabric" }
    // Cobblemon 공식 메이븐
    maven("https://maven.impactdev.net/repository/development/") { name = "ImpactDev (Cobblemon)" }
}

loom {
    // Cobblemon 소스/예제와 동일한 Mojang 매핑을 사용 (ServerPlayer, Component 등)
    runs {
        named("server") {
            runDir = "run/server"
        }
        named("client") {
            runDir = "run/client"
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:$loaderVersion")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    modImplementation("net.fabricmc:fabric-language-kotlin:$fabricKotlinVersion")

    // Cobblemon (Fabric) - 개발/실행 시 함께 로드됨, 배포 jar 에는 포함하지 않음
    modImplementation("com.cobblemon:fabric:$cobblemonVersion")
}

tasks.processResources {
    val props = mapOf(
        "version" to project.version,
        "minecraft_version" to minecraftVersion,
        "loader_version" to loaderVersion,
        "fabric_kotlin_version" to fabricKotlinVersion,
        "cobblemon_version" to cobblemonVersion.substringBefore('+'),
    )
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
    options.encoding = "UTF-8"
}


