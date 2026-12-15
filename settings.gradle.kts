pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}

rootProject.name = "PicoSpatialStarter"

include(
    ":app",
    ":core:contracts",
    ":core:geometry",
    ":core:orchestrator",
    ":feature:input",
    ":feature:obstacle",
    ":feature:enhancement",
    ":feature:pointing",
    ":feature:recognition",
    ":feature:feedback",
    ":testing:fakes",
    ":shared:ios-kit",
    ":adapter:pico",
    ":adapter:ai-android",
)
