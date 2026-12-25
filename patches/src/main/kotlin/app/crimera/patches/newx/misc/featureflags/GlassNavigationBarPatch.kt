/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.featureflags

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.newx.utils.setNewXFeatureFlag
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.FloatEncodedValue

private const val GLASS_PACKAGE = "Lcom/x/ui/common/glass/"
private const val HAZE_GLASS_PACKAGE = "Ldev/chrisbanes/haze/glass/"
private const val EXPANSION_ANIMATION_LABEL = "GlassBottomBarExpansion"
private const val GLASS_NAVIGATION_BAR_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/GlassNavigationBar;"
private const val GLASS_BOTTOM_NAV_FEATURE_SWITCH = "android_x_lite_glass_bottom_nav_enabled"

// RLX: from X 12.53 the glass bottom bar composable has no animation label. It picks the transition of its tab
// indicator by manufacturer, the one string it has.
private const val BAR_MANUFACTURER_STRING = "samsung"

private val glassLogger: java.util.logging.Logger =
    java.util.logging.Logger.getLogger("NewX: Glass navigation bar")

/** A sub-step that could not be located is skipped with a warning instead of failing the whole patch. */
private fun warnSkipped(step: String, reason: String) {
    glassLogger.warning("Glass navigation bar: $step was not applied ($reason); continuing with the rest")
}

/**
 * RLX: performance switches of X 12.53 that draw the glass with fewer layers or at a quarter of the resolution, so
 * that it looks patchy. The patch turns them off.
 */
private val GLASS_QUALITY_FEATURE_SWITCHES =
    listOf(
        "x_android_performance_lean_glass_bottom_bar_layers_enabled",
        "x_android_performance_lean_clear_glass_enabled",
        "x_android_performance_lean_home_header_and_pill_haze_enabled",
        "x_android_performance_quarter_res_chrome_haze_enabled",
        "x_lite_infra_haze_adaptive_performance_enabled",
    )

/** The feature switch accessor that reads the glass bottom navigation switch. */
private object GlassBottomNavFeatureSwitchFingerprint : Fingerprint(
    strings = listOf(GLASS_BOTTOM_NAV_FEATURE_SWITCH),
)

/** Stock expanded bar height (dp). */
private val STOCK_HEIGHT_BITS = java.lang.Float.floatToRawIntBits(62.0f)

/** RLX: stock collapsed bar height (dp), a static field next to the expanded height from X 12.53. */
private val STOCK_COLLAPSED_HEIGHT_BITS = java.lang.Float.floatToRawIntBits(56.0f)

/** Stock tint alphas of the glass styles: 0.75 for the primary style, 0.5 and 0.4 for the dock styles. */
private val STOCK_TINT_ALPHA_BITS =
    setOf(0.75f, 0.5f, 0.4f).map { java.lang.Float.floatToRawIntBits(it) }.toSet()

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Instruction.floatLiteralBitsOrNull(): Int? =
    if (opcode == Opcode.CONST_HIGH16 || opcode == Opcode.CONST) {
        (this as? NarrowLiteralInstruction)?.narrowLiteral
    } else {
        null
    }

private fun Instruction.methodReferenceOrNull(): MethodReference? =
    (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.isMathMaxFloat(): Boolean =
    opcode == Opcode.INVOKE_STATIC &&
        methodReferenceOrNull()?.let {
            it.definingClass == "Ljava/lang/Math;" && it.name == "max" &&
                it.parameterTypes.map(CharSequence::toString) == listOf("F", "F") && it.returnType == "F"
        } == true

private fun Instruction.isString(value: String): Boolean =
    (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) &&
        ((this as ReferenceInstruction).reference as? StringReference)?.string == value

/** `invoke-static` that keeps working for registers that the 35c form cannot encode. */
private fun invokeWithRegister(
    register: Int,
    descriptor: String,
) = if (register <= 15) {
    "invoke-static {v$register}, $descriptor"
} else {
    "invoke-static/range {v$register .. v$register}, $descriptor"
}


/**
 * Static float fields of this class that hold [bits] (e.g. 62.0f), whether the value is the field's encoded
 * initial value or is stored in `<clinit>` from a float/int/double/long constant (some X variants initialise
 * the height there, so there is no initialValue to match).
 */
private fun ClassDef.staticFloatFieldsWithValue(bits: Int, intValue: Int): Set<String> {
    val fields = mutableSetOf<String>()
    staticFields.forEach { field ->
        if (field.type == "F" &&
            (field.initialValue as? FloatEncodedValue)?.value?.let {
                java.lang.Float.floatToRawIntBits(it) == bits
            } == true
        ) {
            fields += "$type->${field.name}"
        }
    }
    val clinit = methods.firstOrNull { it.name == "<clinit>" } ?: return fields
    val doubleBits = java.lang.Double.doubleToRawLongBits(intValue.toDouble())
    // Registers currently known to hold the target value, per representation.
    val floatRegs = mutableSetOf<Int>()
    val intRegs = mutableSetOf<Int>()
    val wideRegs = mutableSetOf<Int>()
    fun forget(register: Int) {
        floatRegs -= register
        intRegs -= register
        wideRegs -= register
    }
    clinit.code().forEach { instruction ->
        when (instruction.opcode) {
            Opcode.CONST, Opcode.CONST_HIGH16 -> {
                val register = (instruction as OneRegisterInstruction).registerA
                forget(register)
                if ((instruction as? NarrowLiteralInstruction)?.narrowLiteral == bits) floatRegs += register
            }
            Opcode.CONST_4, Opcode.CONST_16 -> {
                val register = (instruction as OneRegisterInstruction).registerA
                forget(register)
                if ((instruction as? NarrowLiteralInstruction)?.narrowLiteral == intValue) intRegs += register
            }
            Opcode.CONST_WIDE, Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE_HIGH16 -> {
                val register = (instruction as OneRegisterInstruction).registerA
                forget(register)
                forget(register + 1)
                val wide = (instruction as? WideLiteralInstruction)?.wideLiteral
                if (wide == doubleBits || wide == intValue.toLong()) wideRegs += register
            }
            Opcode.INT_TO_FLOAT, Opcode.DOUBLE_TO_FLOAT, Opcode.LONG_TO_FLOAT -> {
                val two = instruction as TwoRegisterInstruction
                val holds = when (instruction.opcode) {
                    Opcode.INT_TO_FLOAT -> two.registerB in intRegs
                    else -> two.registerB in wideRegs
                }
                forget(two.registerA)
                if (holds) floatRegs += two.registerA
            }
            Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
            Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16 -> {
                val two = instruction as TwoRegisterInstruction
                val wasFloat = two.registerB in floatRegs
                val wasInt = two.registerB in intRegs
                val wasWide = two.registerB in wideRegs
                forget(two.registerA)
                if (wasFloat) floatRegs += two.registerA
                if (wasInt) intRegs += two.registerA
                if (wasWide) wideRegs += two.registerA
            }
            Opcode.SPUT -> {
                val register = (instruction as OneRegisterInstruction).registerA
                val field = (instruction as ReferenceInstruction).reference as FieldReference
                if (register in floatRegs && field.type == "F") {
                    fields += "${field.definingClass}->${field.name}"
                }
            }
            else -> Unit
        }
    }
    return fields
}

/** Field references (`class->name`) of static float fields read by these classes. */
private fun List<ClassDef>.sgetFloatFieldRefs(): Set<String> =
    flatMap { classDef ->
        classDef.methods.flatMap { method ->
            method.code().mapNotNull { instruction ->
                if (instruction.opcode != Opcode.SGET) return@mapNotNull null
                val field = (instruction as ReferenceInstruction).reference as FieldReference
                if (field.type == "F") "${field.definingClass}->${field.name}" else null
            }
        }
    }.toSet()

private fun mutableMethodOf(
    classType: String,
    method: Method,
): MutableMethod =
    mutableClassDefBy(classType).methods.first {
        it.name == method.name &&
            it.returnType == method.returnType &&
            it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
    }

/** Routes the glass bottom navigation feature switch through the on/off setting. */
private fun MutableMethod.overrideFeatureSwitch() {
    val code = instructions
    val keyIndex = code.indexOfFirst { it.isString(GLASS_BOTTOM_NAV_FEATURE_SWITCH) }
    val readIndex =
        (keyIndex + 1 until code.size).firstOrNull { index ->
            code[index].methodReferenceOrNull()?.let { it.returnType == "Z" && it.parameterTypes.isNotEmpty() } == true
        } ?: throw PatchException("Glass bottom navigation feature switch read was not found")
    val moveResult = code[readIndex + 1]
    if (moveResult.opcode != Opcode.MOVE_RESULT) {
        throw PatchException("Unexpected instruction after glass bottom navigation feature switch read: $moveResult")
    }
    val register = (moveResult as OneRegisterInstruction).registerA
    addInstructions(
        readIndex + 2,
        """
            ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->isEnabled(Z)Z")}
            move-result v$register
        """,
    )
}

/** Replaces each `const` of the stock bar height with the patched height. */
private fun MutableMethod.replaceHeightLiterals(
    bits: Int = STOCK_HEIGHT_BITS,
    getter: String = "getHeight",
): Int {
    val indices =
        instructions.withIndex().filter { (_, it) -> it.floatLiteralBitsOrNull() == bits }
    indices.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        replaceInstruction(index, "invoke-static {}, $GLASS_NAVIGATION_BAR_DESCRIPTOR->$getter()F")
        addInstructions(index + 1, "move-result v$register")
    }
    return indices.size
}


/**
 * Replaces an int height constant that is converted to float right away (`const 62; int-to-float`), a form
 * some X variants use instead of the float literal. Only constants with that conversion nearby are touched.
 */
private fun MutableMethod.replaceIntHeightLiterals(
    intValue: Int,
    getter: String = "getHeight",
): Int {
    val code = instructions
    val indices = code.withIndex().filter { (index, instruction) ->
        (instruction.opcode == Opcode.CONST_4 || instruction.opcode == Opcode.CONST_16) &&
            (instruction as? NarrowLiteralInstruction)?.narrowLiteral == intValue &&
            (index + 1..minOf(index + 3, code.lastIndex)).any { next ->
                code[next].opcode == Opcode.INT_TO_FLOAT &&
                    (code[next] as TwoRegisterInstruction).registerB ==
                    (instruction as OneRegisterInstruction).registerA
            }
    }
    indices.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        replaceInstruction(index, "invoke-static {}, $GLASS_NAVIGATION_BAR_DESCRIPTOR->$getter()F")
        addInstructions(
            index + 1,
            """
                move-result v$register
                float-to-int v$register, v$register
            """,
        )
    }
    return indices.size
}

/** RLX: `lerp(Float, Int, Int): Int` of Compose, with which X 12.53 grows the bar from collapsed to expanded. */
private fun Instruction.isIntLerp(): Boolean =
    (opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE) &&
        methodReferenceOrNull()?.let {
            it.returnType == "I" && it.parameterTypes.map(CharSequence::toString) == listOf("F", "I", "I")
        } == true

/**
 * Replaces each read of a field that holds the stock bar height with the patched height. From X 12.53 the height
 * is a static field of the glass classes, read where it was a literal before.
 */
private fun MutableMethod.replaceHeightFieldReads(
    heightFields: Set<String>,
    getter: String = "getHeight",
): Int {
    val indices =
        instructions.withIndex().filter { (_, it) ->
            it.opcode == Opcode.SGET &&
                ((it as ReferenceInstruction).reference as FieldReference).let { field ->
                    "${field.definingClass}->${field.name}" in heightFields
                }
        }
    indices.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        replaceInstruction(index, "invoke-static {}, $GLASS_NAVIGATION_BAR_DESCRIPTOR->$getter()F")
        addInstructions(index + 1, "move-result v$register")
    }
    return indices.size
}

/** Routes the stock tint alphas of the glass styles through the extension. */
private fun MutableMethod.scaleTintAlphaLiterals(): Int {
    val indices =
        instructions.withIndex().filter { (_, it) ->
            it.floatLiteralBitsOrNull()?.let { bits -> bits in STOCK_TINT_ALPHA_BITS } == true
        }
    indices.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        addInstructions(
            index + 1,
            """
                ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->scaleTintAlpha(F)F")}
                move-result v$register
            """,
        )
    }
    return indices.size
}

/** Adds the extra distance to the bar's bottom padding (`max(4dp, navigation inset)`). */
private fun MutableMethod.adjustBottomPadding() {
    val maxIndex =
        instructions.withIndex().singleOrNull { (_, it) -> it.isMathMaxFloat() }?.index
            ?: throw PatchException("Glass bottom bar padding was not found")
    val moveResult = instructions[maxIndex + 1]
    if (moveResult.opcode != Opcode.MOVE_RESULT) {
        throw PatchException("Unexpected instruction after glass bottom bar padding: $moveResult")
    }
    val register = (moveResult as OneRegisterInstruction).registerA
    addInstructions(
        maxIndex + 2,
        """
            ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->adjustBottomPadding(F)F")}
            move-result v$register
        """,
    )
}

/** Lets every return of the expansion-state getter report an expanded bar when Keep expanded is on. */
private fun MutableMethod.overrideExpandedState() {
    val returns = instructions.withIndex().filter { (_, it) -> it.opcode == Opcode.RETURN }
    if (returns.isEmpty()) throw PatchException("Glass bottom bar expansion state has no return")
    returns.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        // A return is often a branch target: keep the branch landing on the override.
        addInstructionsAtControlFlowLabel(
            index,
            """
                ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->isExpanded(Z)Z")}
                move-result v$register
            """.trimIndent(),
        )
    }
}

/**
 * The method of the bar's bottom padding (`max(4dp, navigation inset)`): the glass bottom bar composable itself,
 * or, from X 12.50, a helper of the glass classes that it calls (X uses the helper elsewhere too, so that what is
 * placed above the bar moves up with it).
 */
private fun bottomPaddingMethod(
    glassClasses: List<ClassDef>,
    barClass: ClassDef,
    barMethod: Method,
): Pair<ClassDef, Method>? {
    if (barMethod.code().count { it.isMathMaxFloat() } == 1) return barClass to barMethod
    return barMethod
        .code()
        .filter { it.opcode == Opcode.INVOKE_STATIC }
        .mapNotNull { it.methodReferenceOrNull() }
        .filter { it.definingClass.startsWith(GLASS_PACKAGE) && it.returnType == "F" }
        .firstNotNullOfOrNull { reference ->
            val classDef = glassClasses.firstOrNull { it.type == reference.definingClass } ?: return@firstNotNullOfOrNull null
            classDef.methods
                .firstOrNull { method ->
                    method.name == reference.name &&
                        method.returnType == "F" &&
                        method.parameterTypes.map(CharSequence::toString) ==
                        reference.parameterTypes.map(CharSequence::toString) &&
                        method.code().count { it.isMathMaxFloat() } == 1
                }?.let { classDef to it }
        }
}

/** The glass bottom bar composable: it animates the bar expansion under a fixed label. */
private fun ClassDef.expansionMethodOrNull(): Method? =
    methods.firstOrNull { method -> method.code().any { it.isString(EXPANSION_ANIMATION_LABEL) } }

/** RLX: the glass bottom bar composable of X 12.53, which has no animation label. */
private fun ClassDef.barMethodOrNull(): Method? =
    methods.firstOrNull { method -> method.code().any { it.isString(BAR_MANUFACTURER_STRING) } }

/**
 * The no-argument boolean getter whose result targets the expansion animation. RLX: from X 12.53 it is the first
 * such getter of the composable, read where the expansion animation is created.
 */
private fun Method.expansionStateGetter(): MethodReference? {
    val code = code()
    val labelIndex = code.indexOfFirst { it.isString(EXPANSION_ANIMATION_LABEL) }
    val getters =
        (if (labelIndex >= 0) code.subList(0, labelIndex) else code)
            .mapNotNull { it.methodReferenceOrNull()?.takeIf { _ -> it.opcode == Opcode.INVOKE_VIRTUAL } }
            .filter {
                it.definingClass.startsWith(GLASS_PACKAGE) && it.parameterTypes.isEmpty() && it.returnType == "Z"
            }
    return if (labelIndex >= 0) getters.lastOrNull() else getters.firstOrNull()
}

/** The glass styles holder: its static initializer builds the Haze glass styles. */
private fun ClassDef.isGlassStylesHolder(): Boolean =
    methods.firstOrNull { it.name == "<clinit>" }?.code()?.count { instruction ->
        instruction.opcode == Opcode.SPUT_OBJECT &&
            ((instruction as ReferenceInstruction).reference as FieldReference).type.startsWith(HAZE_GLASS_PACKAGE)
    }?.let { it >= 4 } == true

@Suppress("unused")
// LOCKED ON by owner requirement (2026-12-25): "Дай установку чтобы не выключался при будущих
// версиях" / "Да так чтобы в коде тоже другой бот не выключал его". This patch must stay
// default = true, there are deliberately no on/off toggles, and the extension forces the bar
// on regardless of stored settings. The verifyGlassNavigationBarLockedOn Gradle task fails
// the build if the default is flipped to false or the forced-on code is removed.
val newXGlassNavigationBarPatch =
    patch(
        default = true, // RLX: selected by default (Piko: false)
        name = "NewX: Glass navigation bar",
        description = "Enables the translucent, blurred glass bottom navigation bar (locked on by owner requirement).",
    ) {
        unsupportedOnMount() // RLX: on by default (Piko: off by default)
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXExtensionPatch, featureFlagPatch) // RLX: featureFlagPatch for the quality switches



        execute {
            // Every sub-step is fail-soft: a part that cannot be located on this X variant is logged and
            // skipped, so the user still gets the glass bar instead of a failed patch.
            runCatching {
                requireExactlyOne(
                    "NewX glass bottom navigation feature switch read",
                    GlassBottomNavFeatureSwitchFingerprint.scopedMatchAll(),
                ).method.overrideFeatureSwitch()
            }.onFailure { warnSkipped("feature switch override", it.message ?: it.toString()) }

            // RLX: full quality glass, see GLASS_QUALITY_FEATURE_SWITCHES. Applied even if the glass
            // classes below cannot be located.
            GLASS_QUALITY_FEATURE_SWITCHES.forEach { switch ->
                runCatching { setNewXFeatureFlag(switch, enabled = false) }
                    .onFailure { warnSkipped("quality switch $switch", it.message ?: it.toString()) }
            }

            val glassClasses = buildList { classDefForEach { if (it.type.startsWith(GLASS_PACKAGE)) add(it) } }
            if (glassClasses.isEmpty()) {
                warnSkipped("glass bar height, bottom offset, Keep expanded and tint", "glass UI classes were not found")
                return@execute
            }

            // Compact bar: its minimum height, measure policy and collapse offset all use the stock 62dp.
            // The height may be a float literal, an int constant converted to float, or a static field
            // (encoded initial value or stored in <clinit>), in the glass classes or in a holder class
            // whose field the glass code reads.
            var heightLiterals = 0
            glassClasses.forEach { classDef ->
                classDef.methods
                    .filter { method ->
                        method.code().any { it.floatLiteralBitsOrNull() == STOCK_HEIGHT_BITS }
                    }
                    .forEach { method ->
                        heightLiterals += mutableMethodOf(classDef.type, method).replaceHeightLiterals()
                    }
                classDef.methods.forEach { method ->
                    heightLiterals += mutableMethodOf(classDef.type, method).replaceIntHeightLiterals(62)
                }
            }

            val glassReadFields = glassClasses.sgetFloatFieldRefs()
            val heightFields = mutableSetOf<String>()
            val collapsedFields = mutableSetOf<String>()
            glassClasses.forEach { classDef ->
                heightFields += classDef.staticFloatFieldsWithValue(STOCK_HEIGHT_BITS, 62)
                collapsedFields += classDef.staticFloatFieldsWithValue(STOCK_COLLAPSED_HEIGHT_BITS, 56)
            }
            // Fields held outside the glass package but read by the glass code.
            val externalDefiningClasses =
                glassReadFields.map { it.substringBefore("->") }
                    .filter { !it.startsWith(GLASS_PACKAGE) }
                    .toSet()
            if (externalDefiningClasses.isNotEmpty()) {
                classDefForEach { classDef ->
                    if (classDef.type !in externalDefiningClasses) return@classDefForEach
                    heightFields += classDef.staticFloatFieldsWithValue(STOCK_HEIGHT_BITS, 62)
                        .filter { it in glassReadFields }
                    collapsedFields += classDef.staticFloatFieldsWithValue(STOCK_COLLAPSED_HEIGHT_BITS, 56)
                        .filter { it in glassReadFields }
                }
            }
            // Collapsed height only counts next to the expanded height or where the glass code reads it,
            // so an unrelated 56dp field elsewhere in the glass classes is left alone.
            val heightClasses = heightFields.map { it.substringBefore("->") }.toSet()
            collapsedFields.retainAll { field ->
                field.substringBefore("->") in heightClasses || field in glassReadFields
            }

            fun replaceFieldReadsEverywhere(fields: Set<String>, getter: String): Int {
                if (fields.isEmpty()) return 0
                var replaced = 0
                glassClasses.forEach { classDef ->
                    classDef.methods
                        .filter { method ->
                            method.code().any { instruction ->
                                instruction.opcode == Opcode.SGET &&
                                    ((instruction as ReferenceInstruction).reference as FieldReference).let {
                                        "${it.definingClass}->${it.name}" in fields
                                    }
                            }
                        }
                        .forEach { method ->
                            replaced += mutableMethodOf(classDef.type, method)
                                .replaceHeightFieldReads(fields, getter)
                        }
                }
                return replaced
            }
            heightLiterals += replaceFieldReadsEverywhere(heightFields, "getHeight")
            // The collapsed height shrinks with the expanded height, so the bar never grows when it collapses.
            replaceFieldReadsEverywhere(collapsedFields, "getCollapsedHeight")

            // X 12.53 also has both heights as literals in the layout of the tab indicator, a lambda that
            // the compiler moved out of the glass classes. The 62/56 pair with the int lerp is a confident
            // sign on its own, so this runs even when no height field was found. Reads of a confirmed
            // height field in such a lambda are replaced too.
            val pairMethods = buildList {
                classDefForEach { classDef ->
                    if (classDef.type.startsWith(GLASS_PACKAGE)) return@classDefForEach
                    classDef.methods.forEach { method ->
                        val code = method.code()
                        val hasPair = code.any { it.floatLiteralBitsOrNull() == STOCK_HEIGHT_BITS } &&
                            code.any { it.floatLiteralBitsOrNull() == STOCK_COLLAPSED_HEIGHT_BITS }
                        val readsHeightField = code.any { instruction ->
                            instruction.opcode == Opcode.SGET &&
                                ((instruction as ReferenceInstruction).reference as FieldReference).let {
                                    "${it.definingClass}->${it.name}" in heightFields
                                }
                        }
                        if ((hasPair || readsHeightField) && code.any { it.isIntLerp() }) {
                            add(classDef.type to method)
                        }
                    }
                }
            }
            pairMethods.forEach { (type, method) ->
                mutableMethodOf(type, method).apply {
                    heightLiterals += replaceHeightLiterals()
                    replaceHeightLiterals(STOCK_COLLAPSED_HEIGHT_BITS, "getCollapsedHeight")
                    heightLiterals += replaceHeightFieldReads(heightFields, "getHeight")
                    replaceHeightFieldReads(collapsedFields, "getCollapsedHeight")
                }
            }
            glassLogger.info(
                "Glass bottom bar height: $heightLiterals replacement(s), " +
                    "${heightFields.size} height field(s), ${collapsedFields.size} collapsed field(s), " +
                    "${pairMethods.size} indicator lambda(s)",
            )
            if (heightLiterals == 0) {
                warnSkipped(
                    "compact bar height",
                    "stock 62dp height was not found on this X variant; the bar keeps its stock height",
                )
            }

            // Bottom offset and scroll collapse: both live in the glass bottom bar composable.
            // RLX: X 12.53 no longer labels the expansion animation; there the composable is found by its string.
            val bar =
                glassClasses.firstNotNullOfOrNull { classDef ->
                    classDef.expansionMethodOrNull()?.let { classDef to it }
                } ?: glassClasses.firstNotNullOfOrNull { classDef ->
                    classDef.barMethodOrNull()?.let { classDef to it }
                }
            if (bar == null) {
                warnSkipped("bottom offset and Keep expanded", "glass bottom bar composable was not found")
            } else {
                val (barClass, barMethod) = bar
                val padding = bottomPaddingMethod(glassClasses, barClass, barMethod)
                if (padding == null) {
                    warnSkipped("bottom offset", "glass bottom bar padding was not found")
                } else {
                    runCatching {
                        mutableMethodOf(padding.first.type, padding.second).adjustBottomPadding()
                    }.onFailure { warnSkipped("bottom offset", it.message ?: it.toString()) }
                }

                val expansionGetter = barMethod.expansionStateGetter()
                if (expansionGetter == null) {
                    warnSkipped("Keep expanded", "glass bottom bar expansion state was not found")
                } else {
                    runCatching {
                        val stateClass = glassClasses.firstOrNull { it.type == expansionGetter.definingClass }
                            ?: throw PatchException("Glass bottom bar state class was not found")
                        val stateGetter =
                            stateClass.methods.firstOrNull {
                                it.name == expansionGetter.name &&
                                    it.parameterTypes.isEmpty() && it.returnType == "Z"
                            } ?: throw PatchException("Glass bottom bar expansion state getter was not found")
                        mutableMethodOf(stateClass.type, stateGetter).overrideExpandedState()
                    }.onFailure { warnSkipped("Keep expanded", it.message ?: it.toString()) }
                }
            }

            // Lighter glass: tint alphas of the glass styles.
            val stylesHolder = glassClasses.singleOrNull { it.isGlassStylesHolder() }
            if (stylesHolder == null) {
                warnSkipped("glass tint", "glass styles holder was not found")
            } else {
                runCatching {
                    val clinit = stylesHolder.methods.first { it.name == "<clinit>" }
                    if (mutableMethodOf(stylesHolder.type, clinit).scaleTintAlphaLiterals() == 0) {
                        warnSkipped("glass tint", "glass style tint alphas were not found")
                    }
                }.onFailure { warnSkipped("glass tint", it.message ?: it.toString()) }
            }
        }
    }
