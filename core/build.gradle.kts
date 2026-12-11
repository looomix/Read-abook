// SPDX-License-Identifier: Apache-2.0
plugins {
    kotlin("jvm") version "2.0.21"
    kotlin("plugin.serialization") version "2.0.21"
}

group = "com.readabook"
version = "1.1.0-opt"

base { archivesName.set("readabook-core") }

kotlin { jvmToolchain(21) }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    api("org.mozilla:rhino:1.7.15")
    api("org.jsoup:jsoup:1.18.1")
    api("org.xerial:sqlite-jdbc:3.46.1.0")
    api("com.google.zxing:core:3.5.3")
    api("org.apache.pdfbox:pdfbox:3.0.3")
}

tasks.withType<Test> { useJUnit() }
