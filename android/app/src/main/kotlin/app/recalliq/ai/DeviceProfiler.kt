package app.recalliq.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import app.recalliq.domain.port.LlmBackend

/** What this phone can run. Picked once at startup; see docs/ARCHITECTURE.md §5.3. */
enum class DeviceTier(val label: String) {
    /** Fast path only: facts, hybrid search, extractive answers. */
    LITE("Lite: search and exact answers"),
    /** Small model (Gemma 3 1B class) on GPU or CPU. */
    STANDARD("Standard: small on-device model"),
    /** Larger model (Gemma 4 E2B class) allowed; NPU tried first. */
    PLUS("Plus: larger on-device model"),
}

data class DeviceProfile(
    val tier: DeviceTier,
    val totalRamBytes: Long,
    val is64Bit: Boolean,
    val sdkInt: Int,
    val soc: String,
) {
    /** Largest model file this phone should load. Roughly half the RAM is kept for Android and other apps. */
    val maxModelBytes: Long get() = when (tier) {
        DeviceTier.LITE -> 0
        DeviceTier.STANDARD -> 1_500L * MB
        DeviceTier.PLUS -> 3_500L * MB
    }

    /** Backends to try, best first. NPU only on the Plus tier, where vendor builds exist. */
    val backendLadder: List<LlmBackend> get() = when (tier) {
        DeviceTier.LITE -> emptyList()
        DeviceTier.STANDARD -> listOf(LlmBackend.GPU, LlmBackend.CPU)
        DeviceTier.PLUS -> listOf(LlmBackend.NPU, LlmBackend.GPU, LlmBackend.CPU)
    }

    companion object {
        const val MB = 1024L * 1024L
        private const val GB = 1024L * MB
        // totalMem reports a little less than the marketing size, so the cut-offs sit just below 6 and 8 GB.
        private const val STANDARD_MIN_RAM = 5L * GB + 512L * MB
        private const val PLUS_MIN_RAM = 7L * GB + 512L * MB

        fun detect(context: Context): DeviceProfile {
            val am = context.getSystemService(ActivityManager::class.java)
            val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val is64 = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
            val tier = when {
                !is64 || am.isLowRamDevice -> DeviceTier.LITE
                mem.totalMem >= PLUS_MIN_RAM -> DeviceTier.PLUS
                mem.totalMem >= STANDARD_MIN_RAM -> DeviceTier.STANDARD
                else -> DeviceTier.LITE
            }
            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
            return DeviceProfile(tier, mem.totalMem, is64, Build.VERSION.SDK_INT, soc)
        }
    }
}
