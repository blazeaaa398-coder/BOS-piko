plugins {
    id("ru.vyarus.animalsniffer")
}

group = "crimera"

val smaliRevision = libs.versions.smali.get()
configurations.configureEach {
    // Older libraries request the GitHub Packages group, which would bundle a second Patcher in the MPP.
    exclude(group = "app.morphe", module = "morphe-patcher")

    // Gradle orders smali's commit hashes as versions, so older transitive revisions can win.
    resolutionStrategy.eachDependency {
        if (requested.group == "com.github.MorpheApp.smali") useVersion(smaliRevision)
    }
}

patches {
    about {
        name = "Piko"
        description = "Morphe patches focused on Twitter, NewX and Instagram"
        source = "git@github.com:crimera/piko.git"
        author = "crimera"
        contact = "na"
        website = "https://github.com/crimera/piko"
        license = "GNU General Public License v3.0"
    }
}

dependencies {
    // Patch code runs inside Morphe Manager on the devices that can run the supported X builds,
    // whose oldest supported minSdkVersion is 29. The Gummy Bears signature describes that
    // runtime: Android 29 plus D8 backports.
    add("signature", "com.toasttab.android:gummy-bears-api-29:0.15.0@signature")

    compileOnly("com.github.REAndroid:ARSCLib:a28c6fb2a7")

    // Used by JsonGenerator.
    implementation(libs.gson)

    implementation(libs.morphe.patches.library)

    // Typed Dalvik emission (https://github.com/crimera/morphe-bytecode).
    implementation("crimera:morphe-bytecode:0.1.5")

    // Settings DSL and registry injection shared with the other piko patch sets.
    implementation(libs.piko.patches.library)

    testImplementation(kotlin("test"))
}

tasks {
    processResources {
        dependsOn(":extensions:instagram:generateRecommendedFlags")
        from(rootProject.file("docs/mappings/recommended_flags")) {
            include("*.json")
            into("instagram/recommended_flags")
        }
        from(rootProject.file("NOTICE"))
        from(rootProject.file("extensions/instagram/src/main/java/app/morphe/extension/instagram/theme/mcu/LICENSE")) {
            into("licenses/material-color-utilities")
        }
    }

    matching { it.name == "check" || it.name == "buildAndroid" || it.name == "jar" }.configureEach {
        dependsOn("animalsnifferMain")
    }

    register<JavaExec>("checkStringResources") {
        description = "Checks resource strings for invalid formatting"

        dependsOn(compileKotlin)

        classpath = sourceSets["main"].runtimeClasspath
        mainClass.set("app.morphe.util.resource.CheckStringKt")
    }

    register<JavaExec>("checkExtensionDescriptors") {
        description = "Checks patch-side extension descriptors against the built extension dex files"
        group = "verification"

        dependsOn(classes)

        classpath = sourceSets["main"].runtimeClasspath
        mainClass.set("app.crimera.tools.lint.ExtensionDescriptorLinterKt")
        args(
            "--extensions=${layout.buildDirectory.dir("resources/main/extensions").get().asFile.absolutePath}",
            "--sources=${projectDir.resolve("src/main/kotlin").absolutePath}",
        )
        if (providers.gradleProperty("extensionDescriptorReportOnly").isPresent) {
            args("--report-only")
        }
    }

    register<JavaExec>("generatePatchesList") {
        description = "Build patch with patch list"

        dependsOn(build)

        classpath = sourceSets["main"].runtimeClasspath
        mainClass.set("app.morphe.util.PatchListGeneratorKt")
    }
    // Used by gradle-semantic-release-plugin.
    publish {
        dependsOn("generatePatchesList")
    }
}

// LOCKED ON by owner requirement (2026-12-25): the glass navigation bar must not be
// turned off in future versions. This task fails the build if the patch default is
// flipped, on/off toggles return, or the extension stops forcing the bar on.
val verifyGlassNavigationBarLockedOn by tasks.registering {
    val patchFile = rootProject.file("patches/src/main/kotlin/app/crimera/patches/newx/misc/featureflags/GlassNavigationBarPatch.kt")
    val extensionFile = rootProject.file("extensions/newx/src/main/java/app/morphe/extension/newx/misc/GlassNavigationBar.java")
    inputs.files(patchFile, extensionFile)
    doLast {
        val patch = patchFile.readText()
        val extension = extensionFile.readText()
        check("LOCKED ON by owner requirement" in patch && "LOCKED ON by owner requirement" in extension) {
            "Glass navigation bar locked-on guard comment was removed"
        }
        val patchBody = patch.substringAfter("val newXGlassNavigationBarPatch")
        check("default = true" in patchBody) {
            "Glass navigation bar patch default must stay true (locked on by owner requirement)"
        }
        check(patchBody.lines().none { it.trim().startsWith("default = false") || it.trim().startsWith("defaultValue = false") }) {
            "Glass navigation bar patch must not contain a false default (locked on by owner requirement)"
        }
        check("newx.navigation.glass_navigation_bar" !in patch) {
            "Glass navigation bar on/off toggles must not return (locked on by owner requirement)"
        }
        check("boolean isEnabled(boolean stockEnabled) {\n        return true;" in extension) {
            "GlassNavigationBar.isEnabled must stay forced true (locked on by owner requirement)"
        }
        check("boolean isExpanded(boolean stockExpanded) {\n        return true;" in extension) {
            "GlassNavigationBar.isExpanded must stay forced true (locked on by owner requirement)"
        }
    }
}
tasks.matching { it.name in setOf("generatePatchesList", "buildAndroid", "jar") }.configureEach {
    dependsOn(verifyGlassNavigationBarLockedOn)
}
