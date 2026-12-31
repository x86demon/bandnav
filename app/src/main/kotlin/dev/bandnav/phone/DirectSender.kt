package dev.bandnav.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import dev.bandnav.core.Device
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Locks a small secret away. */
interface SecretBox {
    fun lock(content: ByteArray): ByteArray
    fun open(locked: ByteArray): ByteArray
}

/** With a key that the phone made and that cannot leave its key store. */
class KeystoreBox : SecretBox {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    override fun lock(content: ByteArray): ByteArray = Cipher.getInstance(KIND).run { init(Cipher.ENCRYPT_MODE, key()); iv + doFinal(content) }
    override fun open(locked: ByteArray): ByteArray = Cipher.getInstance(KIND).run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, locked, 0, 12)); doFinal(locked, 12, locked.size - 12) }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val NAME = "band"
        const val KIND = "AES/GCM/NoPadding"
    }
}

/** The key of each band, encrypted. It is used only to log in to that band, and shown only when the user unlocks it: never logged or backed up. */
class BandKey(context: Context, private val box: SecretBox) {
    private val store = context.getSharedPreferences("band", Context.MODE_PRIVATE)
    private var names by mutableStateOf(store.all.keys.toSet())
    /** There is a key for any band. */
    val saved get() = names.any { it.startsWith("key") }

    // Older versions kept one key without a name, for a Band 9 Pro.
    private fun entry(band: Band?): String? = listOfNotNull(band?.let { "key " + it.address }, "key".takeIf { band == null || band.device == Device.BAND_9_PRO }).find { it in names }
    fun has(band: Band) = entry(band) != null

    /** False when the text is no key or the phone cannot keep it safe. */
    fun save(text: String, band: Band? = null): Boolean {
        val key = BandLink.key(text) ?: return false
        val locked = runCatching { box.lock(key) }.getOrNull() ?: return false
        store.edit { putString(if (band == null) "key" else "key " + band.address, Base64.encodeToString(locked, Base64.NO_WRAP)) }
        names = store.all.keys.toSet()
        return true
    }

    fun remove(band: Band? = null) {
        val old = entry(band) ?: return
        store.edit { remove(old) }
        names = store.all.keys.toSet()
    }

    /** The key without a name let BandNav into this band, so it belongs to it. */
    fun adopt(band: Band) {
        if (entry(band) != "key") return
        store.edit { putString("key " + band.address, store.getString("key", null)); remove("key") }
        names = store.all.keys.toSet()
    }

    /** For the user's eyes. */
    fun text(band: Band): String? = read(band)?.joinToString("") { "%02x".format(it) }

    fun read(band: Band? = null): ByteArray? = entry(band)?.let { store.getString(it, null) }?.let { runCatching { box.open(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull() }
}

class Band(val name: String, val address: String) {
    /** Null: BandNav makes nothing for it. */
    val device: Device? get() = Device.of(name) ?: Device.BAND_9_PRO.takeIf { "Band 9 Pro" in name }
}

/** An open link to a band. */
interface BandSocket : Closeable {
    val input: InputStream
    val output: OutputStream
}

/** The bands this phone is paired with, of those BandNav makes watchfaces for. hidden: addresses the user has forgotten here. */
open class Bands(private val context: Context, private val hidden: () -> Set<String> = { emptySet() }) {
    /** Throws SecurityException without the permission. */
    open fun paired(): List<Band> = known().filter { it.address !in hidden() }
    open fun forgotten(): List<Band> = known().filter { it.address in hidden() }

    @SuppressLint("MissingPermission")
    private fun known(): List<Band> {
        val all = context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().map { Band(it.name.orEmpty(), it.address) }
        return all.filter { it.device in OFFERED }.sortedBy { it.name }
    }

    /** Not connected yet, so that it can be closed while it tries. */
    @SuppressLint("MissingPermission")
    open fun socket(band: Band): Pair<BandSocket, () -> Unit> {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: throw IOException("no Bluetooth")
        val s = adapter.getRemoteDevice(band.address).createRfcommSocketToServiceRecord(SERIAL)
        return object : BandSocket {
            override val input get() = s.inputStream
            override val output get() = s.outputStream
            override fun close() = s.close()
        } to { s.connect() }
    }

    private companion object { val SERIAL: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb") }
}

/** A watchface on its way to the band. made: when, to know later which version is there. */
class Parcel(val number: Int, val name: String, val face: File, val made: Long, val device: Device = Device.BAND_9_PRO) { val id get() = device.id(number) }

/** Sends watchfaces to the band without Gadgetbridge, one after the other. The link stays open until the user has read the result. */
class DirectSender(private val scope: CoroutineScope, private val hub: BandHub, private val bands: Bands) {
    sealed interface State {
        class Choose(val bands: List<Band>, val parcels: List<Parcel>) : State
        /** which: such as "2 of 3, Saturday loop", when there are several. */
        class Sending(val share: Float?, val about: String, val which: String? = null) : State
        /** staying: the band was connected for a hike already. */
        /** left: names of routes that were not sent, because they are made for another device. */
        class Done(val chosen: Boolean, val about: String, val band: Band, val staying: Boolean, val count: Int = 1, val left: List<String> = emptyList()) : State
        /** Nothing was sent: this band is connected, and the watchface is for another device. */
        class Other(val band: Band, val parcels: List<Parcel>) : State
        class Failed(val text: String) : State
    }

    var state by mutableStateOf<State?>(null); private set
    private var work: Job? = null

    fun send(all: List<Parcel>, to: Band? = null) {
        if (work?.isActive == true || all.isEmpty()) return
        val band = to ?: hub.current ?: try {
            val paired = bands.paired()
            val fit = paired.filter { b -> all.any { it.device == b.device } }
            if (fit.size > 1) { state = State.Choose(fit, all); return }
            fit.firstOrNull() ?: return fail(if (paired.isEmpty()) BandHub.NO_BAND else "This watchface is made for ${all.first().device.title}, and none is paired with this phone. Nothing was sent.")
        } catch (e: SecurityException) {
            return fail(BandHub.NO_PERMISSION)
        }
        // Compared before the first byte leaves the phone.
        val parcels = all.filter { it.device == band.device }
        if (parcels.isEmpty()) { state = State.Other(band, all); return }
        val left = (all - parcels.toSet()).map { it.name }
        state = State.Sending(null, band.name)
        work = scope.launch {
            var arrived = 0
            val end = try {
                hub.use(band) { link ->
                    var info = hub.ask(band, link)
                    room(parcels, info)?.let { throw BandRefused(it) }
                    var chosen = false
                    for ((i, p) in parcels.withIndex()) {
                        val about = about(band, info)
                        val which = if (parcels.size == 1) null else "${i + 1} of ${parcels.size}, ${p.name}"
                        val content = p.face.readBytes()
                        if (Device.madeFor(content) != band.device) throw BandRefused(FaceRules.WRONG_DEVICE)
                        val began = SystemClock.elapsedRealtime()
                        chosen = link.install(p.id, content, info) { share -> scope.launch { if (state is State.Sending) state = State.Sending(share, about, which) } }
                        Log.i("BandNav", "sent ${content.size} bytes in ${(SystemClock.elapsedRealtime() - began) / 1000} s")
                        arrived++
                        hub.arrived(p.number, p.made)
                        info = hub.ask(band, link, sent = true)
                    }
                    State.Done(chosen, about(band, info), band, hub.current != null, parcels.size, left)
                }
            } catch (e: BandRefused) {
                State.Failed(e.message!!)
            } catch (e: BandGone) {
                State.Failed(when (e.why) {
                    BandGone.Why.NO_LINK -> NO_LINK
                    BandGone.Why.SILENT -> BandHub.STOPPED
                    BandGone.Why.BROKE -> "The link broke. Keep the band near the phone and try again."
                })
            } catch (e: IOException) {
                State.Failed("The watchface could not be read.")
            }
            if (state is State.Sending) state = if (end is State.Failed && arrived > 0) State.Failed("$arrived of ${parcels.size} are on the band. ${end.text}") else end
            if (end is State.Failed) hub.release()
        }
    }

    private fun about(band: Band, info: BandInfo) = listOfNotNull(band.name, info.battery?.let { b -> "battery $b %" }, info.free?.let { f -> "${megabytes(f)} free" }).joinToString(", ")

    /** Several files are not begun when they do not all fit. A single one is judged when it is installed: it may take the place of an old one. */
    private fun room(parcels: List<Parcel>, info: BandInfo): String? {
        val all = parcels.sumOf { it.face.length() }
        val free = info.free ?: return null
        return if (parcels.size > 1 && all > free) "These ${parcels.size} routes need ${megabytes(all)}, and the band has ${megabytes(free)} free. Send fewer, or delete a watchface on the band." else null
    }

    private fun fail(text: String) { state = State.Failed(text) }

    /** Closes the message and stops what still runs. The link ends too, unless the band stays connected for a hike. */
    fun stop() {
        val before = state
        state = null
        if (before is State.Sending) { work?.cancel(); hub.cut() } else hub.release()
    }

    companion object {
        const val NO_LINK = BandHub.NO_LINK
    }
}
