package app.morphe.extension.newx.misc;


/**
 * Settings bridge for the NewX glass bottom navigation bar.
 *
 * <p>The glass bar ships behind the {@code android_x_lite_glass_bottom_nav_enabled} feature
 * switch. The patch routes that switch, the bar's stock dimensions, its tint alphas and its
 * scroll-collapse state through this class.
 */
@SuppressWarnings("unused")
public final class GlassNavigationBar {
    // LOCKED ON by owner requirement (2026-12-25): "Дай установку чтобы не выключался при будущих
    // версиях" / "Да так чтобы в коде тоже другой бот не выключал его" — the glass navigation bar
    // must stay enabled in code, so no future version or another bot can turn it off by flipping a
    // default or a stored setting. isEnabled/isExpanded therefore ignore settings entirely.
    // The verifyGlassNavigationBarLockedOn Gradle task fails the build if this is changed.

    /** Expanded bar height (stock: 62dp). */
    private static final float HEIGHT_DP = 50.0f;
    /** Extra distance between the bar and the bottom edge of the screen. */
    private static final float BOTTOM_OFFSET_DP = 14.0f;
    /** Multiplier for the stock glass tint alphas. */
    private static final float TINT_ALPHA_SCALE = 0.5f;

    private GlassNavigationBar() {
    }

    /** Glass bar feature switch: locked on, see the owner-requirement note above. */
    public static boolean isEnabled(boolean stockEnabled) {
        return true;
    }

    /** Expanded bar height in dp. Replaces the stock 62dp. */
    public static float getHeight() {
        return HEIGHT_DP;
    }

    // RLX: X 12.53 collapses the bar to 56dp; it shrinks in the same ratio as the expanded height.
    /** Collapsed bar height in dp. Replaces the stock 56dp. */
    public static float getCollapsedHeight() {
        return HEIGHT_DP * 56.0f / 62.0f;
    }

    /** Raises the bar above its stock bottom padding. */
    public static float adjustBottomPadding(float stockDp) {
        return stockDp + BOTTOM_OFFSET_DP;
    }

    /** Lightens the stock glass tint; the glass bar is locked on. */
    public static float scaleTintAlpha(float stockAlpha) {
        return stockAlpha * TINT_ALPHA_SCALE;
    }

    /** Keeps the bar expanded: locked on, see the owner-requirement note above. */
    public static boolean isExpanded(boolean stockExpanded) {
        return true;
    }

}
