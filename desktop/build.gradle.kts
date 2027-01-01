import org.jetbrains.compose.desktop.application.dsl.TargetFormat

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17

        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

val zedVersion = (project.property("danivpn.versionName") as String).substringBefore("-")

val generateVersion = tasks.register("generateVersion") {
    val out = layout.buildDirectory.dir("generated/version")
    val version = zedVersion
    val code = (project.property("danivpn.versionCode") as String).trim()
    // Dan.vpn: shares of the free-configs key (CI secrets DANI_FK1/DANI_FK2); empty locally, never in source.
    val fk1 = providers.environmentVariable("DANI_FK1").orElse("").get()
    val fk2 = providers.environmentVariable("DANI_FK2").orElse("").get()
    inputs.property("version", version)
    inputs.property("code", code)
    inputs.property("fk", (fk1 + fk2).hashCode())
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile.resolve("dev/cluvex/zedsecure/desktop")
        dir.mkdirs()
        dir.resolve("BuildVersion.kt").writeText(
            "package dev.cluvex.zedsecure.desktop\n\ninternal const val BUILD_VERSION = \"$version\"\n" +
                "internal const val BUILD_CODE = $code\n" +
                "internal const val DANI_FK1 = \"$fk1\"\ninternal const val DANI_FK2 = \"$fk2\"\n",
        )
    }
}

kotlin.sourceSets.main {
    kotlin.srcDir(generateVersion)
}

configurations.configureEach {
    resolutionStrategy {
        force(
            "org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}",
            "org.jetbrains.kotlin:kotlin-stdlib-jdk7:${libs.versions.kotlin.get()}",
            "org.jetbrains.kotlin:kotlin-stdlib-jdk8:${libs.versions.kotlin.get()}",
        )
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = System.getenv("ZEDSECURE_LIVE_TUN") == "1"
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3.mp)
    implementation(libs.compose.components.resources)
    implementation(libs.lifecycle.viewmodel.compose.mp)
    implementation(libs.lifecycle.runtime.compose.mp)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.compose.native.tray)
    implementation(libs.jna)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.compose.ui:ui-test:${libs.versions.composeMultiplatform.get()}")
    testImplementation("org.junit.platform:junit-platform-launcher")
}

compose.desktop {
    application {
        mainClass = "dev.cluvex.zedsecure.desktop.GuiKt"
        jvmArgs += listOf(
            "-XX:TieredStopAtLevel=1",
            "-Xms48m",
            "-Xmx768m",
            "-XX:+UseSerialGC",
            "-XX:MinHeapFreeRatio=10",
            "-XX:MaxHeapFreeRatio=25",
        )
        if (System.getProperty("os.name").startsWith("Linux")) {
            jvmArgs += listOf("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED")
        }
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi, TargetFormat.Exe)
            modules("java.net.http", "jdk.localedata", "jdk.crypto.ec", "java.naming", "jdk.unsupported", "java.management")
            packageName = "Dan.vpn"
            packageVersion = zedVersion
            description = "Dan.vpn VPN client"
            vendor = "Dan.vpn"
            copyright = "Dan.vpn. Licensed under AGPL-3.0."
            licenseFile.set(rootProject.file("LICENSE"))
            linux {
                iconFile.set(project.file("icons/danvpn.png"))
                packageName = "danvpn"
                debMaintainer = "Danvpn2@users.noreply.github.com"
                menuGroup = "Network"
                appCategory = "net"
                shortcut = true
            }
            windows {
                iconFile.set(project.file("icons/danvpn.ico"))
                menuGroup = "Dan.vpn"
                shortcut = true
                dirChooser = true
                perUserInstall = false
                // Fixed so new versions upgrade the old install in place.
                upgradeUuid = "6f1d2b0e-7c3a-4d55-9a1e-2b8d3c4e5f60"
            }
            macOS {
                iconFile.set(project.file("icons/danvpn.icns"))
                bundleID = "vpn.dan.desktop"
                minimumSystemVersion = "12.0"
            }
        }
    }
}
