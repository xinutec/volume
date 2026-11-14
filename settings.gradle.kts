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

rootProject.name = "volume"

// Two modules, split at I/O.
//
// :protocol holds the vendor wire formats and the thoth HTTP contract with no Android
// dependency, so `./gradlew :protocol:test` needs no phone, adb, pairing or network. It
// also holds the transport interface, so recorded sessions replay against the real
// drivers. :app holds what needs a device: RFCOMM, GATT, LE scanning, HTTP, permissions,
// UI.
include(":protocol")
include(":app")
