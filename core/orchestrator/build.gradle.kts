plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

dependencies {
    api(project(":core:contracts"))
    implementation(project(":core:geometry"))
    implementation(project(":feature:input"))
    implementation(project(":feature:obstacle"))
    implementation(project(":feature:enhancement"))
    implementation(project(":feature:pointing"))
    implementation(project(":feature:recognition"))
    implementation(project(":feature:feedback"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
