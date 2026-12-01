package com.example.tripchecker.ui.common

/** A display mode, copied out of `android.view.Display.Mode` so the choice below is JVM-testable. */
data class DisplayModeSpec(
    val id: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
    /** Rates this mode can switch to seamlessly (API 31+); null when the platform doesn't say. */
    val seamlessRates: List<Float>? = null,
)

/** Picks the display mode to request while scrolling. Pure: no Android types. */
object RefreshModePicker {
    private const val EPSILON = 1f

    /**
     * The fastest mode up to [maxRate] with [current]'s resolution (never a resolution switch) that [current] can
     * reach seamlessly when the platform lists its seamless rates (no blank-screen mode change). Stateless, so the
     * answer is the same whether the screen is idle at 60 Hz or already boosted. Null when that mode is no faster
     * than the slowest one at this resolution (a 60 Hz-only screen): request nothing and leave the default alone.
     */
    fun pick(current: DisplayModeSpec, supported: List<DisplayModeSpec>, maxRate: Float): DisplayModeSpec? {
        val sameResolution = supported.filter { it.width == current.width && it.height == current.height }
        val slowest = sameResolution.minOfOrNull { it.refreshRate } ?: return null
        val best =
            sameResolution
                .filter { it.refreshRate <= maxRate + EPSILON }
                .filter { mode -> mode.id == current.id || current.canSwitchSeamlesslyTo(mode.refreshRate) }
                .maxByOrNull { it.refreshRate }
                ?: return null
        return best.takeIf { it.refreshRate > slowest + EPSILON }
    }

    private fun DisplayModeSpec.canSwitchSeamlesslyTo(rate: Float): Boolean =
        seamlessRates?.any { kotlin.math.abs(it - rate) < EPSILON } ?: true
}
