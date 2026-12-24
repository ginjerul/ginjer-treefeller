import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    `java-library`
    id("org.jetbrains.kotlin.jvm") version "2.3.0"
    id("xyz.jpenilla.resource-factory-bukkit-convention") version "1.3.0"
    id("com.gradleup.shadow") version "9.2.1"
}

version = "0.1.0"
description = "Cut the trunk and the whole tree comes down, custom trees too"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

repositories {
    mavenCentral()
    maven { url = uri("https://repo.papermc.io/repository/maven-public/") }
}

// the signatures of GinjerWorldgen's WorldTrees, to compile against. They are not packed: the real classes come from that plugin
val stubs: SourceSet by sourceSets.creating

dependencies {
    "stubsCompileOnly"("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly(stubs.output)
    implementation("org.jetbrains.kotlin:kotlin-stdlib")
    testImplementation(kotlin("test"))
}

tasks {
    withType<JavaCompile> { options.release = 21 }
    test { useJUnitPlatform() }
    withType<ShadowJar> {
        archiveFileName.set("GinjerTreefeller.jar")
        relocate("kotlin", "ginjer.treefeller.shadow.kotlin")
        relocate("org.jetbrains.annotations", "ginjer.treefeller.shadow.annotations")
        relocate("org.intellij.lang.annotations", "ginjer.treefeller.shadow.intellij")
        minimize()
    }
    build { dependsOn(shadowJar) }
}

bukkitPluginYaml {
    name = "GinjerTreefeller"
    main = "ginjer.treefeller.TreefellerPlugin"
    authors.add("ginjer")
    apiVersion = "1.21.11"
    softDepend = listOf("GinjerWorldgen", "nodes", "WorldGuard")
    commands {
        register("treefeller") {
            description = "Turn tree felling on or off for yourself"
            usage = "/treefeller [on|off|reload]"
            aliases = listOf("tf")
        }
    }
    permissions {
        register("treefeller.use") {
            description = "Fell whole trees with an axe"
            default = xyz.jpenilla.resourcefactory.bukkit.Permission.Default.TRUE
        }
        register("treefeller.admin") { description = "Allow /treefeller reload" }
    }
}
