package dev.bandnav.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Schemes

private const val SOURCE = "github.com/x86demon/bandnav"
private const val COFFEE = "buymeacoffee.com/x86demon"

/** Which version this is, who made it and where to ask. The credits that the licences ask for open with a tap. */
@Composable
fun AboutScreen(back: () -> Unit) = Column(Modifier.fillMaxSize().background(hues.ground)) {
    val uri = LocalUriHandler.current
    fun open(page: String) { runCatching { uri.openUri("https://$page") } } // without a browser nothing happens
    var credits by rememberSaveable { mutableStateOf(false) }
    TopBar("About", back)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(60.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text("BandNav", style = Type.title)
                    Text("Version ${BuildConfig.VERSION_NAME}, build ${BuildConfig.VERSION_CODE}")
                    Text("Made by x86demon", color = hues.muted)
                }
            }
        }
        Group {
            row(Icons.folder, "Source code", "GitHub, AGPL 3.0") { open(SOURCE) }
            row(Icons.warning, "Report a problem", "GitHub issues") { open("$SOURCE/issues") }
            row(Icons.food, "Buy me a coffee", COFFEE) { open(COFFEE) }
        }
        Card {
            Heading("Privacy")
            Fine("No account, no ads, no tracking.", 6)
            Fine("Routes stay on this phone. Only map downloads, place search and weather use the internet. The weather service gets a rounded place, about a kilometre exact.")
            Fine("In Hike together only your group can read your name and position.")
        }
        Group { row(Icons.info, "Credits", if (credits) "Tap to close" else "Maps © OpenStreetMap contributors") { credits = !credits } }
        if (credits) Card {
            Heading("Maps")
            Fine("© OpenStreetMap contributors, Open Database License (ODbL), openstreetmap.org/copyright", 6)
            Fine("Region files by Geofabrik, download.geofabrik.de")
            Heading("Weather", Modifier.padding(top = 16.dp))
            Fine("Weather data by Open-Meteo.com (CC BY 4.0)", 6)
            Fine("Weather data provided by OpenWeather, openweathermap.org")
            Fine("Powered by WeatherAPI.com, weatherapi.com")
            Fine("Place names by Open-Meteo.com, from GeoNames")
            Fine("Air quality and UV: Copernicus Atmosphere Monitoring Service, through Open-Meteo.com")
            Heading("Software and font", Modifier.padding(top = 16.dp))
            Fine("Connection to the band written after studying Gadgetbridge, AGPL 3.0", 6)
            Fine("Codes of invitations drawn and read by ZXing, Apache License 2.0")
            Fine("Barlow by the Barlow Project Authors, SIL Open Font License 1.1")
            Heading("Map colours", Modifier.padding(top = 16.dp))
            Fine("Taken from these styles, some changed to stay readable on the wrist.", 6)
            for (s in Schemes.all) if (s.source != "BandNav") Fine("${s.title}: ${s.source}")
            Fine("BandNav is not made, supported or approved by Xiaomi.", 16)
        }
    }
}

@Composable
private fun Fine(text: String, top: Int = 8) = Text(text, Modifier.padding(top = top.dp), color = hues.muted)
