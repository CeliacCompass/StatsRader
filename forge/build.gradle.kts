// StatsRader as a Forge 1.8.9 mod. Builds with Gradle 7.6 (Loom 0.10 targets Gradle 7) on Java 17; the mod is Java 8 bytecode.
plugins {
    java
    id("gg.essential.loom") version "0.10.0.5"
    id("dev.architectury.architectury-pack200") version "0.1.3"
    id("com.github.johnrengelman.shadow") version "7.1.2"
}

group = "local.bedwarstab"
version = property("modVersion") as String

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(8))
}

loom {
    runConfigs {
        remove(getByName("server"))
        // Development runs never touch the real settings and keys in %LOCALAPPDATA%\BedwarsTab.
        getByName("client") {
            vmArg("-Dbedwarstab.dataDir=" + file("run/statsrader-data").absolutePath)
        }
    }
    forge {
        pack200Provider.set(dev.architectury.pack200.java.Pack200Adapter())
    }
}

// The stats logic is shared with the desktop app and the Badlion agent: compiled from ../src, never copied by hand.
// These files must stay Java 8 compatible.
val sharedSources = tasks.register<Sync>("sharedSources") {
    from("../src/shared") {
        include("local/bedwarstab/config/DataPaths.java", "local/bedwarstab/config/DisplaySettings.java", "local/bedwarstab/config/ColumnOrder.java", "local/bedwarstab/config/ServerHosts.java")
    }
    from("../src/core") {
        include("local/bedwarstab/core/StatsService.java", "local/bedwarstab/core/StatsLookup.java", "local/bedwarstab/core/Blacklists.java", "local/bedwarstab/core/Prestige.java", "local/bedwarstab/core/RoundStartTracker.java")
    }
    into(layout.buildDirectory.dir("generated/shared"))
}
sourceSets.main {
    java.srcDir(sharedSources)
}

// Bundled into the mod jar under our own package, so other mods and Minecraft's old Gson never clash with it.
val shadowImpl: Configuration by configurations.creating {
    configurations.implementation.get().extendsFrom(this)
}

repositories {
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:1.8.9")
    mappings("de.oceanlabs.mcp:mcp_stable:22-1.8.9")
    forge("net.minecraftforge:forge:1.8.9-11.15.1.2318-1.8.9")
    shadowImpl("com.google.code.gson:gson:2.10.1")
}

tasks {
    withType<JavaCompile> {
        options.encoding = "UTF-8"
    }
    // Forge 1.8.9's LaunchWrapper only runs on Java 8; Gradle itself runs on Java 17.
    withType<JavaExec>().configureEach {
        javaLauncher.set(project.javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(8)) })
    }
    processResources {
        inputs.property("version", project.version)
        filesMatching("mcmod.info") {
            expand("version" to project.version)
        }
        // Gson is bundled; Apache License 2.0 requires its license to travel with the jar.
        from("../packaging/licenses/gson/LICENSE.txt") {
            into("META-INF/licenses/gson")
        }
    }
    jar {
        archiveClassifier.set("without-deps")
        destinationDirectory.set(layout.buildDirectory.dir("intermediates"))
    }
    shadowJar {
        archiveClassifier.set("non-obfuscated-with-deps")
        destinationDirectory.set(layout.buildDirectory.dir("intermediates"))
        configurations = listOf(shadowImpl)
        relocate("com.google.gson", "local.bedwarstab.shaded.gson")
        // The shared logic gets the mod's own package. Otherwise classes with the same names from StatsRader's
        // agent.jar (on the class path of every Java program when "always start with StatsRader" is on) win,
        // and Forge's Java 8 cannot read their Java 17 bytecode.
        relocate("local.bedwarstab.config", "local.bedwarstab.forge.shared.config")
        relocate("local.bedwarstab.core", "local.bedwarstab.forge.shared.core")
    }
    remapJar {
        input.set(shadowJar.get().archiveFile)
        archiveBaseName.set("StatsRader-Forge")
    }
    assemble {
        dependsOn(remapJar)
    }
}
