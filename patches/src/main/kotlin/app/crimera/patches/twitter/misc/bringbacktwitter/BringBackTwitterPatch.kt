/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.twitter.misc.bringbacktwitter

import app.crimera.patches.twitter.utils.Constants.COMPATIBILITY_X
import app.crimera.utils.replaceStringsInFile
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patches.all.misc.resources.addAppResources
import app.morphe.patches.all.misc.resources.addResourcesPatch
import app.morphe.util.ResourceGroup
import app.morphe.util.asSequence
import app.morphe.util.copyResources
import app.morphe.util.findElementByAttributeValue
import org.w3c.dom.Element

@Suppress("unused")
val bringBackTwitterPatch =
    patch(
        name = "Bring back twitter",
        description = "Bring back old twitter logo and name",
        default = false,
    ) {
        compatibleWith(COMPATIBILITY_X)
        category("Old patches")

        dependsOn(addResourcesPatch)

        execute {
            addAppResources("twitter-bring-back")

            // region Change app name

            document("AndroidManifest.xml").use { document ->
                val application = document.getElementsByTagName("application").item(0) as Element
                application.setAttribute("android:label", "Twitter")
            }

            // endregion

            // region Change app icons

            val mipmapIcons =
                arrayOf(
                    "ic_launcher_twitter.webp",
                    "ic_launcher_twitter_round.webp",
                    "ic_launcher_twitter_foreground.webp",
                )

            val drawableIcons =
                arrayOf(
                    "ic_vector_twitter.xml",
                    "ic_vector_x.xml",
                    "ic_vector_home.xml",
                    "ic_vector_twitter_white.xml",
                    "ic_vector_home_stroke.xml",
                    "splash_screen_icon.xml",
                )

            val sizes =
                arrayOf(
                    "xxxhdpi",
                    "xxhdpi",
                    "xhdpi",
                    "hdpi",
                    "mdpi",
                )

            // drawable icons
            sizes
                .map { "drawable-$it" }
                .plus("drawable")
                .map {
                    if (it == "drawable") {
                        ResourceGroup(it, *drawableIcons)
                    } else {
                        ResourceGroup(it, "ic_stat_twitter.webp")
                    }
                }.forEach {
                    copyResources("twitter/bringbacktwitter", it)
                }

            // mipmap icons
            sizes
                .map { "mipmap-$it" }
                .map {
                    if (it == "mipmap-xxhdpi") {
                        ResourceGroup(it, *mipmapIcons.plus("fg_launcher_twitter.webp"))
                    } else {
                        ResourceGroup(it, *mipmapIcons)
                    }
                }.forEach {
                    copyResources("twitter/bringbacktwitter", it)
                }

            // endregion

            // region Bring back twitter blue
            // BOS: every step below is cosmetic and optional. Newer X builds
            // (12.48.1) no longer ship ocf_twitter_logo.xml, and opening a
            // missing layout used to abort the whole patching run with
            // FileNotFoundException. Skip whatever is absent instead.
            val twitterBlueColor = "@color/twitter_blue"
            listOf(
                "res/layout/ocf_twitter_logo.xml",
                "res/layout/channels_toolbar_main.xml",
            ).forEach { layoutPath ->
                if (!resourceFile(layoutPath).exists()) return@forEach
                document(layoutPath).use {
                    val imageView =
                        it.getElementsByTagName("ImageView").item(0) as? Element
                            ?: return@use
                    imageView.setAttribute("app:tint", twitterBlueColor)
                }
            }

            if (resourceFile("res/values/colors.xml").exists()) {
                document("res/values/colors.xml").use {
                    it
                        .getElementsByTagName("color")
                        .asSequence()
                        .find { color ->
                            (color as Element).getAttribute("name") == "ic_launcher_background"
                        }?.textContent = twitterBlueColor
                }
            }

            // Splashscreen to blue
            if (resourceFile("res/values/styles.xml").exists()) {
                document("res/values/styles.xml").use { document ->
                    val styleElement =
                        document.childNodes.findElementByAttributeValue(
                            "name",
                            "Theme.LaunchScreen",
                        ) ?: return@use

                    val itemElement =
                        styleElement.childNodes.findElementByAttributeValue(
                            "name",
                            "windowSplashScreenBackground",
                        ) ?: return@use
                    itemElement.textContent = twitterBlueColor
                }
            }
            // endregion

            /*
             * Instead of defining strings in the map, replaces texts directly.
             * Reason: https://t.me/pikopatches/1/17339
             */
            // BOS: Japanese strings are optional too; split APKs may not
            // carry values-ja at all.
            if (
                resourceFile("res/values-ja/strings.xml").exists() &&
                resourceFile("res/values-ja/arrays.xml").exists()
            ) {
                replaceStringsInFile(
                    ResourceGroup("values-ja", "strings.xml", "arrays.xml"),
                    replacements =
                        mapOf(
                            "X" to "Twitter",
                            "ポスト" to "ツイート",
                        ),
                )
            }

            // endregion
        }
    }
