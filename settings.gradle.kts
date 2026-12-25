pluginManagement {
    repositories {
        google()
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

rootProject.name = "SmartSaver"

listOf(
    ":packages:sdk-kotlin" to "packages/sdk-kotlin",
    ":packages:shared-core" to "packages/shared-core",
    ":apps:android" to "apps/android",
).forEach { (projectPath, dirPath) ->
    if (file(dirPath).isDirectory) {
        include(projectPath)
    }
}
