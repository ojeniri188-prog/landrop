import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}

group = "com.landrop"
version = "1.0.0"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.json:json:20240303")

    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(17)
}

compose.desktop {
    application {
        mainClass = "com.landrop.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8")

        nativeDistributions {
            targetFormats(TargetFormat.AppImage, TargetFormat.Exe)
            packageName = "LanDrop"
            packageVersion = "1.0.9"
            description = "LAN Drop - local file transfer"
            vendor = "LAN Drop"
            modules("java.instrument", "java.sql", "jdk.unsupported", "java.naming")
            windows {
                iconFile.set(project.file("icons/landrop.ico"))
                menuGroup = "LAN Drop"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "5c9f7d20-3d0b-4f6a-9d3e-2b1c8a7e4f10"
            }
        }
    }
}