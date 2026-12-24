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

rootProject.name = "nomad"

// Shared by the apps that offer their own update.
include(":update")
include(":apps:gluon")
include(":apps:hyperlist")
include(":apps:relay")
include(":apps:astro")
include(":apps:orrery")
include(":apps:watchit")
include(":apps:amardice")
include(":apps:rpnx")
include(":apps:vox")
include(":apps:scribe")
include(":apps:gazette")
include(":apps:ref")
include(":apps:onepage")
include(":apps:books")
include(":apps:fresh")
include(":apps:gaze")
include(":apps:outside")
include(":apps:pointer")
include(":apps:prism")
include(":apps:science")
include(":apps:fleet")
include(":apps:ferry")
include(":apps:vault")
include(":apps:zone")
