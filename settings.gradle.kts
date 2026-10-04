pluginManagement { repositories { gradlePluginPortal() } }
rootProject.name = "MythicItems"
include(":ConfigurableCrafts", ":ItemLock")
project(":ConfigurableCrafts").projectDir = file("../BountySMP/ConfigurableCrafts")
project(":ItemLock").projectDir = file("../BountySMP/ItemLock")
