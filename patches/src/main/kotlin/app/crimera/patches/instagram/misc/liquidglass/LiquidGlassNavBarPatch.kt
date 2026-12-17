/*
 * BOS port of southstar21dev/southstar21-patches "Liquid Glass navigation bar"
 * (GPL-3.0; glass drawable code from Kyant0/AndroidLiquidGlass, Apache-2.0,
 * see LICENSES/AndroidLiquidGlass-Apache-2.0.txt).
 * Only the glass patch was ported: no community/mascot/ads code, no network.
 */

package app.crimera.patches.instagram.misc.liquidglass

import app.crimera.patches.instagram.misc.extension.sharedExtensionPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION_CLASS =
    "Lapp/southstar21/extension/instagram/liquidglass/LiquidGlassNavBarPatch;"
private const val HOOKS_CLASS = "Lapp/southstar21/extension/instagram/InstagramHooks;"
private const val SETTINGS_ROW_CLASS =
    "Lapp/southstar21/extension/instagram/settings/SettingsScreenRow;"

private object MainActivityWindowFocusFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/mainactivity/InstagramMainActivity;",
    name = "onWindowFocusChanged",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Z"),
)

private object MainActivityConstructorFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/mainactivity/InstagramMainActivity;",
    name = "<init>",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    parameters = listOf(),
)

private const val SETTINGS_SCREEN_VIEW_MODEL =
    "Lcom/instagram/settings2/core/viewmodel/SettingsScreenViewModel;"

private object SettingsScreenCreateViewFingerprint : Fingerprint(
    name = "onCreateView",
    returnType = "Landroid/view/View;",
    parameters = listOf(
        "Landroid/view/LayoutInflater;",
        "Landroid/view/ViewGroup;",
        "Landroid/os/Bundle;",
    ),
    custom = { _, classDef ->
        classDef.methods.any { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == SETTINGS_SCREEN_VIEW_MODEL &&
                method.parameterTypes.map(Any::toString) == listOf(classDef.type)
        }
    },
)

private object BlurRadiusFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS,
    name = "blurRadiusDp",
    returnType = "I",
)

private object RefractionStrengthFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS,
    name = "refractionPercent",
    returnType = "I",
)

private object ExtendContentFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS,
    name = "extendContentBehindBar",
    returnType = "Z",
)

/**
 * The video player's "play in a SurfaceView" check: the only method calling the
 * container's `getEnforceTextureView()`, a name that survives obfuscation.
 */
private object UseSurfaceViewFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(),
    custom = { method, _ ->
        method.implementation?.instructions?.any { instruction ->
            ((instruction as? ReferenceInstruction)?.reference as? MethodReference)
                ?.name == "getEnforceTextureView"
        } == true
    },
)

/** Passes every object this method returns through [hook] and returns its result. */
private fun MutableMethod.hookReturnedObjects(hook: String) {
    val returns = instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN_OBJECT }
        .map { it.index }
    check(returns.isNotEmpty()) { "$name returns no object" }
    returns.asReversed().forEach { index ->
        val register = (instructions[index] as OneRegisterInstruction).registerA
        replaceInstruction(index, "invoke-static/range { v$register .. v$register }, $hook")
        addInstructions(
            index + 1,
            """
                move-result-object v$register
                check-cast v$register, Landroid/view/View;
                return-object v$register
            """,
        )
    }
}

/** Hooks the glass entry points into InstagramMainActivity and the settings screen. */
private val liquidGlassHooksPatch = bytecodePatch {
    execute {
        MainActivityWindowFocusFingerprint.method.addInstruction(
            0,
            "invoke-static { p0 }, $HOOKS_CLASS->onMainActivityWindowFocusChanged(Landroid/app/Activity;)V",
        )

        MainActivityConstructorFingerprint.method.apply {
            val returns = instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_VOID }
                .map { it.index }
            check(returns.isNotEmpty()) { "InstagramMainActivity.<init> has no return-void" }
            returns.asReversed().forEach { index ->
                addInstruction(
                    index,
                    "invoke-static { p0 }, $HOOKS_CLASS->onMainActivityConstructed(Landroid/app/Activity;)V",
                )
            }
        }

        // Glass settings row on Instagram's Settings screen; optional, the
        // profile-page button still opens the menu if this screen is not found.
        SettingsScreenCreateViewFingerprint.methodOrNull?.apply {
            hookReturnedObjects(
                "$SETTINGS_ROW_CLASS->withRow(Landroid/view/View;)Landroid/view/View;",
            )
            addInstruction(
                0,
                "invoke-static/range { p0 .. p0 }, $SETTINGS_ROW_CLASS->creating(Ljava/lang/Object;)V",
            )
        }
    }
}

@Suppress("unused")
val liquidGlassNavBarPatch = bytecodePatch(
    name = "Liquid Glass navigation bar",
    description = "Turns the bottom tab bar into a floating iOS 26 style Liquid Glass pill " +
        "with live background blur and edge refraction (southstar21 port). " +
        "Refraction needs Android 13+, blur needs Android 12+, older versions get a tinted pill. " +
        "Tune it in Instagram under the southstar21 patches menu.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    dependsOn(sharedExtensionPatch, liquidGlassHooksPatch)

    val blurRadius by intOption(
        key = "blurRadius",
        default = 4,
        values = mapOf(
            "Clear" to 2,
            "Default" to 4,
            "Frosted" to 12,
        ),
        title = "Blur radius",
        description = "Blur applied to content behind the bar, in dp.",
        required = true,
    ) { it!! in 0..40 }

    val refractionStrength by intOption(
        key = "refractionStrength",
        default = 60,
        values = mapOf(
            "Off" to 0,
            "Subtle" to 30,
            "Default" to 60,
            "Strong" to 100,
        ),
        title = "Refraction strength",
        description = "How strongly the glass edge bends the content behind it, from 0 to 100.",
        required = true,
    ) { it!! in 0..100 }

    val extendContent by booleanOption(
        key = "extendContentBehindBar",
        default = true,
        title = "Extend content behind bar",
        description = "Lets feeds scroll underneath the bar so there is something to see through the glass. " +
            "Turn off if the last item of a list ends up hidden.",
        required = true,
    )

    execute {
        BlurRadiusFingerprint.method.addInstructions(
            0,
            """
                const/16 v0, $blurRadius
                return v0
            """,
        )

        RefractionStrengthFingerprint.method.addInstructions(
            0,
            """
                const/16 v0, $refractionStrength
                return v0
            """,
        )

        ExtendContentFingerprint.method.addInstructions(
            0,
            """
                const/4 v0, ${if (extendContent == true) 1 else 0}
                return v0
            """,
        )

        // Feed videos play in SurfaceViews the glass cannot blur; route the
        // player's SurfaceView check through the extension. Optional.
        runCatching { UseSurfaceViewFingerprint.method }.getOrNull()?.apply {
            val returns = instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN }
                .map { it.index }
            check(returns.isNotEmpty()) { "$name returns nothing" }
            returns.asReversed().forEach { index ->
                val register = (instructions[index] as OneRegisterInstruction).registerA
                replaceInstruction(
                    index,
                    "invoke-static { v$register }, $EXTENSION_CLASS->useSurfaceView(Z)Z",
                )
                addInstructions(
                    index + 1,
                    """
                        move-result v$register
                        return v$register
                    """,
                )
            }
        }

        // Mark the patch included so its settings show and its code runs.
        Fingerprint(
            definingClass = EXTENSION_CLASS,
            name = "isIncluded",
            returnType = "Z",
            parameters = listOf(),
        ).method.addInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
    }
}
