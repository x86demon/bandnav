package dev.bandnav.phone

import android.app.Application

class BandNavApp : Application() {
    val regions by lazy { Regions(this, filesDir) }
    val routes by lazy { RouteStore(filesDir) }
    val faceFiles by lazy { FaceFiles(assets) }
    val settings by lazy { Settings(this) }
    /** Null in tests. */
    var air: (() -> AirClient)? = { AirClient() }
    val keys by lazy { Keys(this) }
    /** Replaced in tests: there is no key store and no Bluetooth on a PC. */
    var box: SecretBox = KeystoreBox()
    var bands: Bands = Bands(this) { settings.forgotten }
    var pairing: Pairing = Pairing(this)
    var radio: () -> Radio = { BleRadio(this) }
    val bandKey by lazy { BandKey(this, box) }
    val hub by lazy { BandHub(this) }
    /** Replaced in tests, which must not ask a real service. */
    var weather: () -> WeatherClient = { WeatherClient() }
    var places: () -> PlaceSearch = { PlaceSearch() }
}
