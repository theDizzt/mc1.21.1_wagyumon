import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
    id("fabric-loom")
    kotlin("jvm")
}

val modId = property("mod_id") as String
val minecraftVersion = property("minecraft_version") as String
val cobblemonVersion = property("cobblemon_version") as String
val loaderVersion = property("loader_version") as String
val fabricKotlinVersion = property("fabric_kotlin_version") as String

// ── 릴리스 버전 ──────────────────────────────────────────────────────────────
// version.properties 의 update 는 "마지막으로 성공한 릴리스 빌드 번호" 이고, 이번 빌드는 +1 을 쓴다.
// 버전 = <업데이트>.<yyMMdd>  (예: 3.261204),  jar = wagyumon_1.21.1_u3_261204.jar
// 번호를 직접 정하려면: ./gradlew exportJar -PreleaseUpdate=10  (마지막 번호보다 커야 함)
val versionState = file("version.properties")
val lastUpdate = Properties().apply { versionState.inputStream().use { load(it) } }.getProperty("update").trim().toInt()
val nextUpdate = (findProperty("releaseUpdate") as String?)?.trim()?.toInt() ?: (lastUpdate + 1)
if (nextUpdate <= lastUpdate) {
    throw GradleException("releaseUpdate($nextUpdate) 는 마지막 성공 릴리스($lastUpdate) 보다 커야 합니다")
}
val releaseDate: String = LocalDate.now(ZoneId.of("Asia/Seoul")).format(DateTimeFormatter.ofPattern("yyMMdd"))
val releaseName = "u${nextUpdate}_$releaseDate"
val releaseJarName = "${modId}_${minecraftVersion}_$releaseName.jar"

version = "$nextUpdate.$releaseDate"
group = property("maven_group") as String

base {
    archivesName.set(modId)
}

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") { name = "Fabric" }
    // Cobblemon 공식 메이븐
    maven("https://maven.impactdev.net/repository/development/") { name = "ImpactDev (Cobblemon)" }
}

loom {
    // main = 공통 + 서버 코드, client = 클라이언트 전용 코드.
    // main 에서 client 클래스(Minecraft, Screen 등)를 참조하면 컴파일 단계에서 막힌다.
    // (데디케이티드 서버에서 ClassNotFoundException 으로 크래시 나는 것을 방지)
    splitEnvironmentSourceSets()

    mods {
        create(modId) {
            sourceSet(sourceSets["main"])
            sourceSet(sourceSets["client"])
        }
    }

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
    implementation("org.xerial:sqlite-jdbc:3.51.1.0")
    include("org.xerial:sqlite-jdbc:3.51.1.0")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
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

// ── 릴리스 jar / 내보내기 ────────────────────────────────────────────────────
// 배포용 jar 는 remapJar 결과물 (build/libs). dev jar(build/devlibs)·sources jar 는 내보내지 않는다.
tasks.remapJar {
    archiveFileName.set(releaseJarName)
}

// 성공한 릴리스 빌드(build / exportJar)만 업데이트 번호를 올린다. 컴파일·runServer·runClient 는 올리지 않는다.
fun commitRelease() {
    val temp = file("version.properties.tmp")
    temp.writeText("# Last successful release build. The next build uses this number + 1.\nupdate=$nextUpdate\n", Charsets.UTF_8)
    Files.move(temp.toPath(), versionState.toPath(), StandardCopyOption.REPLACE_EXISTING)
    logger.lifecycle("Release $releaseName: saved update counter $nextUpdate")
}

tasks.named("build") {
    doLast { if (!gradle.taskGraph.hasTask(":exportJar")) commitRelease() }
}

tasks.register<Copy>("exportJar") {
    group = "build"
    description = "빌드 후 설치용 모드 jar 를 dist 로 복사한다."
    dependsOn("build")
    from(tasks.remapJar.flatMap { it.archiveFile })
    into(layout.projectDirectory.dir("dist"))
    doLast {
        commitRelease()
        file("dist/latest-export.txt").writeText(releaseJarName + "\n", Charsets.UTF_8)
    }
}
