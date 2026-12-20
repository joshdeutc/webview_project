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
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "NoTubePlayer"
include(":app")
include(":discord_personal")
include(":tapology")
include(":link_trash")
include(":notif_simulator")
include(":anime_sama")
include(":fetlife")
include(":bdsmsutra")
include(":monlycee")
project(":monlycee").projectDir = file("android-app/app")
