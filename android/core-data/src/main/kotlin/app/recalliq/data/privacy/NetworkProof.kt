package app.recalliq.data.privacy

import android.net.TrafficStats
import android.os.Process

/**
 * The kernel's byte counters for this app since it started. Both stay at 0 unless the user
 * downloads a model. A download also sends a little: the request and TCP acknowledgements.
 */
class NetworkProof {
    private val uid = Process.myUid()
    private val sentBefore = TrafficStats.getUidTxBytes(uid)
    private val receivedBefore = TrafficStats.getUidRxBytes(uid)

    // Unsupported counters read -1 both times, which gives 0.
    fun sentSinceLaunch(): Long = (TrafficStats.getUidTxBytes(uid) - sentBefore).coerceAtLeast(0)
    fun receivedSinceLaunch(): Long = (TrafficStats.getUidRxBytes(uid) - receivedBefore).coerceAtLeast(0)
}
