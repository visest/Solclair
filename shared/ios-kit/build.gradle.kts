plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "BlindAssistShared"
            isStatic = true
            export(project(":core:contracts"))
            export(project(":core:geometry"))
            export(project(":core:orchestrator"))
            export(project(":testing:fakes"))
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:contracts"))
            api(project(":core:geometry"))
            api(project(":core:orchestrator"))
            api(project(":testing:fakes"))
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
