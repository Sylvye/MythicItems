pluginManagement { repositories { gradlePluginPortal() } }
rootProject.name = "MythicItems"
include(":ConfigurableCrafts", ":ItemLock")
for (name in listOf("ConfigurableCrafts", "ItemLock")) {
    val bundled = file("../BountySMP/$name")
    project(":$name").projectDir = if (bundled.isDirectory) bundled else file("../$name")
}
val bundledBounties = file("../BountySMP/VanillaBounties")
includeBuild(if (bundledBounties.isDirectory) bundledBounties else file("../VanillaBounties"))
