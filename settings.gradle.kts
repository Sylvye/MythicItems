pluginManagement { repositories { gradlePluginPortal() } }
rootProject.name = "MythicItems"
include(":ConfigurableCrafts", ":ItemLock")
project(":ConfigurableCrafts").projectDir = file("../ConfigurableCrafts")
project(":ItemLock").projectDir = file("../ItemLock")
