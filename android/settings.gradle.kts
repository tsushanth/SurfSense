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
        maven(url = "https://jitpack.io")
    }
}

rootProject.name = "SurfSense"
include(":app")
include(":ratingkit")
project(":ratingkit").projectDir = file("/Users/sushanthtiruvaipati/Documents/GitHub/RatingKit-Android/ratingkit")
include(":enjoy")
project(":enjoy").projectDir = file("/Users/sushanthtiruvaipati/Documents/GitHub/RatingKit-Android/enjoy")
 
include(":usersignal")
project(":usersignal").projectDir = file("/Users/sushanthtiruvaipati/Documents/GitHub/UserSignalKit-Android/usersignal")
