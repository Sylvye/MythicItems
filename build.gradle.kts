plugins { java; id("io.papermc.paperweight.userdev") version "2.0.0-beta.23" }
group = "com.mythicitems"
version = "1.4.18"
allprojects { repositories { mavenCentral(); maven("https://repo.papermc.io/repository/maven-public/") } }
dependencies {
    paperweight.paperDevBundle("26.2.build.129-stable")
    compileOnly(project(":ConfigurableCrafts"))
    compileOnly(project(":ItemLock"))
    compileOnly("me.vanillabounties:VanillaBounties")
    testImplementation("io.papermc.paper:paper-api:26.2.build.129-stable")
    testImplementation(project(":ConfigurableCrafts"))
    testImplementation(project(":ItemLock"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.14.1")
    testImplementation("org.mockito:mockito-core:5.21.0")
    testImplementation("org.mockbukkit.mockbukkit:mockbukkit-v26.2:4.116.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }
tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8"; options.release.set(25) }
tasks.test {
    useJUnitPlatform()
    // Large terrain fixtures should not accumulate across MockBukkit test classes.
    forkEvery = 1
    // Native server services must not replace MockBukkit's registry implementation.
    classpath = classpath.filter { it.name != "mappedServerJar.jar" }
}
tasks.jar { manifest.attributes["paperweight-mappings-namespace"] = "mojang" }
tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("plugin.yml") { expand("version" to project.version) }
}

val nativeChecks = sourceSets.create("nativeChecks") {
    java.srcDir("src/nativeTest/java")
    resources.srcDir("src/nativeTest/resources")
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
}
tasks.register<Jar>("nativeChecksJar") {
    group = "verification"
    dependsOn(nativeChecks.classesTaskName)
    from(nativeChecks.output)
    archiveBaseName.set("MythicItems-native-checks")
    destinationDirectory.set(layout.buildDirectory.dir("native-checks"))
    manifest.attributes["paperweight-mappings-namespace"] = "mojang"
}
