plugins {
    kotlin("jvm") version "2.3.20"
}

group = "me.jayakrishnan"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

val ktor_version: String by project
val logback_version: String by project


dependencies {
    testImplementation(kotlin("test"))
    implementation("io.ktor:ktor-client-core:$ktor_version")
    implementation("io.ktor:ktor-client-cio:$ktor_version")
    implementation("ch.qos.logback:logback-classic:${logback_version}")
}

kotlin {
    jvmToolchain(25)
}

tasks.test {
    useJUnitPlatform()
}