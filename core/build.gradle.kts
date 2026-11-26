import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin/JVM module: Crypt15 decryption, msgstore reading, CSV contacts,
// phone matching, media matching and transcript formatting. It has no Android
// dependencies, so all of it is unit-tested on the JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.libphonenumber)

    testImplementation(libs.junit4)
    testImplementation(libs.sqlite.jdbc)
}
