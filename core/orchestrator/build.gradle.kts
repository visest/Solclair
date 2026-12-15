plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(17)
    jvm {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:contracts"))
            implementation(project(":core:geometry"))
            implementation(project(":feature:input"))
            implementation(project(":feature:obstacle"))
            implementation(project(":feature:enhancement"))
            implementation(project(":feature:pointing"))
            implementation(project(":feature:recognition"))
            implementation(project(":feature:feedback"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
