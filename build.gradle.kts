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
    implementation("io.ktor:ktor-client-core:$ktor_version")
    implementation("io.ktor:ktor-client-cio:$ktor_version")
    implementation("com.squareup.okhttp3:okhttp:5.3.0")
    implementation("ch.qos.logback:logback-classic:${logback_version}")

    testImplementation(kotlin("test"))
    testImplementation("io.ktor:ktor-client-mock:${ktor_version}")
    testImplementation("io.ktor:ktor-server-core:${ktor_version}")
    testImplementation("io.ktor:ktor-server-netty:${ktor_version}")
    testImplementation("io.ktor:ktor-server-auto-head-response:${ktor_version}")
    testImplementation("io.ktor:ktor-server-partial-content:${ktor_version}")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:<version>")
}

kotlin {
    jvmToolchain(25)
}

tasks.test {
    useJUnitPlatform()
}