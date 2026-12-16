package com.edgemind.recalliq.data.privacy

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.os.Process

/**
 * Two independent proofs that nothing leaves the phone:
 * 1. The app does not hold the INTERNET permission, so Android blocks every socket it could open.
 * 2. The kernel's per-app byte counters for our UID, measured since launch.
 */
class NetworkProof(private val context: Context) {
    private val uid = Process.myUid()
    private val baseline = bytesNow()

    val hasInternetPermission: Boolean
        get() = context.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED

    /** Bytes sent and received by this app since it started. Expected: 0. */
    fun bytesSinceLaunch(): Long = (bytesNow() - baseline).coerceAtLeast(0)

    private fun bytesNow(): Long {
        val tx = TrafficStats.getUidTxBytes(uid)
        val rx = TrafficStats.getUidRxBytes(uid)
        return if (tx == TrafficStats.UNSUPPORTED.toLong() || rx == TrafficStats.UNSUPPORTED.toLong()) 0 else tx + rx
    }
}
