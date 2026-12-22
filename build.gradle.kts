plugins {
    alias(libs.plugins.fabric.loom)
}

base {
    archivesName = properties["archives_base_name"] as String
    group = properties["maven_group"] as String
    version = properties["mod_version"] as String
}

repositories {
    mavenCentral()
}

// Fabric API modules are bundled (jar-in-jar) so the server only needs this one jar.
val modInclude: Configuration by configurations.creating

configurations {
    implementation.configure { extendsFrom(modInclude) }
    include.configure { extendsFrom(modInclude) }
}

dependencies {
    minecraft(libs.minecraft)
    implementation(libs.fabric.loader)

    val fapiVersion = libs.versions.fabric.api.get()
    modInclude(fabricApi.module("fabric-api-base", fapiVersion))
    modInclude(fabricApi.module("fabric-command-api-v2", fapiVersion))
    modInclude(fabricApi.module("fabric-lifecycle-events-v1", fapiVersion))
    modInclude(fabricApi.module("fabric-entity-events-v1", fapiVersion))
    // Loads the mod's own data (the normal world's dimension) as a datapack.
    modInclude(fabricApi.module("fabric-resource-loader-v1", fapiVersion))
    // Dev server only (tournaments): the Royale ticket type needs registry sync; the live server has all of Fabric API.
    localRuntime(fabricApi.module("fabric-registry-sync-v0", fapiVersion))
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
}

tasks {
    // The checks are a plain main class: no test framework to download, and `build` works offline.
    test {
        enabled = false
    }
    val unitTest = register<JavaExec>("unitTest") {
        description = "Runs the checks that need no server."
        group = "verification"
        classpath = sourceSets.test.get().runtimeClasspath
        mainClass = "carpetf.bot.UnitTests"
        workingDir = temporaryDir
    }
    check {
        dependsOn(unitTest)
    }

    processResources {
        exclude("**/*.bak-*")
        val propertyMap = mapOf(
            "version" to project.version,
            "minecraft_version" to libs.versions.minecraft.get(),
            "loader_version" to libs.versions.fabric.loader.get(),
            "jdk_version" to libs.versions.jdk.get()
        )
        inputs.properties(propertyMap)
        filesMatching("fabric.mod.json") {
            expand(propertyMap)
        }
    }

    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
    }
}
