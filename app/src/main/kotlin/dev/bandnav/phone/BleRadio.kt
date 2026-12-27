package dev.bandnav.phone

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log

/**
 * Bluetooth LE advertisements: no pairing and no connection. Each message goes out in the old format, which every phone hears.
 * Phones that can, also send all of them in the format for long range.
 */
@SuppressLint("MissingPermission") // asked for before a hike together; start() looks again
class BleRadio(private val context: Context) : Radio {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var scan: ScanCallback? = null
    private val near = Speaker("near")
    private val far = Speaker("far")

    private class Speaker(val name: String) : AdvertisingSetCallback() {
        var set: AdvertisingSet? = null
        var data: AdvertiseData? = null
        override fun onAdvertisingSetStarted(started: AdvertisingSet?, power: Int, status: Int) {
            set = started
            if (status != ADVERTISE_SUCCESS) Log.w("BandNav", "radio $name: not started, $status") else data?.let { runCatching { started?.setAdvertisingData(it) } }
        }
    }

    override val ready get() = scan != null && adapter?.isEnabled == true

    override fun start(tags: List<ByteArray>, heard: (ByteArray) -> Unit): String? {
        stop()
        val adapter = adapter ?: return "This phone has no Bluetooth."
        if (PERMISSIONS.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) return BandHub.NO_PERMISSION
        if (!adapter.isEnabled) return "Bluetooth is off. Switch it on, and your friends appear by themselves."
        val scanner = adapter.bluetoothLeScanner ?: return FAILED
        val advertiser = adapter.bluetoothLeAdvertiser ?: return "The Bluetooth of this phone cannot send to others."
        val long = adapter.isLeCodedPhySupported && adapter.isLeExtendedAdvertisingSupported
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                result.scanRecord?.getManufacturerSpecificData(COMPANY)?.let(heard)
            }
            override fun onScanFailed(code: Int) {
                Log.w("BandNav", "radio: no scan, $code")
                if (scan === this) scan = null // tried again soon
            }
        }
        try {
            // Without a filter Android stops the scan while the screen is off.
            val filters = tags.map { tag -> ScanFilter.Builder().setManufacturerData(COMPANY, tag, ByteArray(tag.size) { -1 }).build() }
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).apply { if (long) setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED) }.build()
            scanner.startScan(filters, settings, callback)
            scan = callback
            near.data = null; far.data = null
            val first = data(tags[0])
            fun parameters() = AdvertisingSetParameters.Builder().setConnectable(false).setScannable(false).setInterval(AdvertisingSetParameters.INTERVAL_MEDIUM).setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
            advertiser.startAdvertisingSet(parameters().setLegacyMode(true).build(), first, null, null, null, near)
            if (long) try {
                advertiser.startAdvertisingSet(parameters().setLegacyMode(false).setPrimaryPhy(BluetoothDevice.PHY_LE_CODED).setSecondaryPhy(BluetoothDevice.PHY_LE_CODED).build(), first, null, null, null, far)
            } catch (e: IllegalArgumentException) {
                Log.w("BandNav", "radio: no long range")
            }
            Log.i("BandNav", "radio on, long range $long")
        } catch (e: SecurityException) {
            stop()
            return BandHub.NO_PERMISSION
        } catch (e: IllegalArgumentException) {
            stop()
            return FAILED
        } catch (e: IllegalStateException) { // switched off right now
            stop()
            return FAILED
        }
        return null
    }

    override fun say(next: ByteArray, all: List<ByteArray>) {
        put(near, data(next))
        put(far, data(all.fold(ByteArray(0)) { a, b -> a + b }))
    }

    private fun put(to: Speaker, data: AdvertiseData) {
        to.data = data
        try { to.set?.setAdvertisingData(data) } catch (e: SecurityException) { /* told at the next start */ } catch (e: IllegalStateException) { /* Bluetooth goes off */ }
    }

    private fun data(bytes: ByteArray) = AdvertiseData.Builder().addManufacturerData(COMPANY, bytes).build()

    override fun stop() {
        try {
            scan?.let { adapter?.bluetoothLeScanner?.stopScan(it) }
            adapter?.bluetoothLeAdvertiser?.let { it.stopAdvertisingSet(near); it.stopAdvertisingSet(far) }
        } catch (e: SecurityException) { /* nothing runs without the permission */ } catch (e: IllegalStateException) { /* Bluetooth is off */ }
        scan = null
        near.set = null
        far.set = null
    }

    companion object {
        /** Free for uses without an own number of the Bluetooth SIG. */
        private const val COMPANY = 0xFFFF
        private const val FAILED = "Bluetooth does not answer. Switch it off and on again."
        val PERMISSIONS = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)
    }
}
