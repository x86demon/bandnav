package dev.bandnav.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable

/** Finds bands and watches nearby and pairs them with the phone, so that nobody types an address. */
@SuppressLint("MissingPermission") // asked before the sheet opens; a refusal is a SecurityException
open class Pairing(private val context: Context) {
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Looks once, about 12 seconds. found gets only devices BandNav knows, some of them twice. Null: Bluetooth is off or refuses. */
    open fun search(found: (Band) -> Unit, end: () -> Unit): Closeable? {
        val bluetooth = adapter?.takeIf { it.isEnabled } ?: return null
        val heard = listen(BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED, BluetoothAdapter.ACTION_DISCOVERY_FINISHED) { intent ->
            val device = intent.device
            if (device == null) return@listen end()
            // The name may come later than the device.
            val name = intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: device.name ?: return@listen
            Band(name, device.address).takeIf { it.device in OFFERED }?.let(found)
        }
        bluetooth.cancelDiscovery()
        if (!bluetooth.startDiscovery()) { heard.close(); return null }
        return Closeable { heard.close(); bluetooth.cancelDiscovery() }
    }

    /** The phone and the watch ask the user meanwhile. False: refused, or nobody answered. */
    open suspend fun pair(band: Band): Boolean {
        val device = adapter?.getRemoteDevice(band.address) ?: return false
        if (device.bondState == BluetoothDevice.BOND_BONDED) return true
        val result = CompletableDeferred<Boolean>()
        val heard = listen(BluetoothDevice.ACTION_BOND_STATE_CHANGED) { intent ->
            if (intent.device?.address != band.address) return@listen
            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0)) { BluetoothDevice.BOND_BONDED -> result.complete(true); BluetoothDevice.BOND_NONE -> result.complete(false) }
        }
        try {
            adapter?.cancelDiscovery()
            return device.createBond() && withTimeoutOrNull(60_000) { result.await() } == true
        } finally {
            heard.close()
        }
    }

    private val Intent.device get() = IntentCompat.getParcelableExtra(this, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)

    private fun listen(vararg actions: String, hear: (Intent) -> Unit): Closeable {
        val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = hear(intent) }
        // Exported, because Bluetooth is an app of its own. Only the system may send these.
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply { actions.forEach(::addAction) }, ContextCompat.RECEIVER_EXPORTED)
        return Closeable { context.unregisterReceiver(receiver) }
    }
}
