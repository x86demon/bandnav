# BandNav

**Hiking navigation on a Xiaomi Smart Band 9 Pro. On the hike the band works alone, without a phone or internet.**

BandNav is an Android app. It takes a GPX route, draws the map around it and packs everything into a watchface for the band. The band then uses its own GPS to show where you are, the next turn and what is ahead.

Free and open source. No account, no ads, no tracking.

![The map on the band, dark and light](docs/images/hero.png)

> **Early version, tested on one band.** The longest real walk so far is 4.6 km. Always carry a second way to navigate in the mountains.

## What it does

**On the band**

- A trail map that turns with you, or stays north up
- The next turn, the trail colours, the distance left and the arrival time
- The whole route in one picture
- What is ahead: turns, huts, water, peaks and the places you chose
- The climb left, sunset, and the weather forecast stored before the hike
- In a city: street names, landmarks, and an arrow to a shop or café near the route
- Vibration before turns while the screen is on

![The five screens](docs/images/screens.png)

**In the app**

- A preview that shows what the band will show, along the whole route
- Ten colour schemes, dark and light
- Your choice of marks: huts, water, views, churches, castles, museums, shops, stations and more
- Places to eat along the route, with opening hours where the map has them
- Several routes prepared at home and sent before the hike

![The app, dark and light](docs/images/app.png)

## What you need

- Xiaomi Smart Band **9 Pro**. The 8 Pro and 10 Pro may work, see [Compatibility](#compatibility)
- A phone with Android 12 or newer
- [Gadgetbridge](https://gadgetbridge.org), or the experimental direct sending of BandNav
- The key of your band, see the [guide](docs/guide.md#2-get-the-key-of-your-band)

## Compatibility

| Band | Status | Screen | Own GPS | Lua watchfaces | Sending |
|---|---|---|---|---|---|
| Smart Band **9 Pro** | **Tested** on a real band | 336 x 480 | Yes | Yes | Gadgetbridge, or directly (experimental) |
| Smart Band **10 Pro** | Not tested, likely to work | 336 x 480 | Yes | Yes, by other projects | Gadgetbridge only |
| Smart Band **8 Pro** | Not tested, may work | 336 x 480 | Yes | Yes, by other projects | Gadgetbridge only |
| Other bands and watches | Not supported | | | | |

The three Pro bands have the same screen size and their own GPS. For the 10 Pro there is a [public sample watchface](https://github.com/m0tral/MiWatchLuaWatchfaces/tree/master/MiBand10Pro/UorbGPS) that reads the GPS and the compass the same way as BandNav. For the 8 Pro I found no such sample, so the GPS is the open question there. Large watchface files, vibration and battery use are not checked on either.

**If you try an untested band:** a faulty watchface can freeze a band. Start with a short route, stay near the charger, and keep another watchface on the band. Then [tell me the result](../../issues), with the model and the firmware version.

## Start

1. Install the APK from [Releases](../../releases).
2. Share a GPX file to BandNav, for example from [Mapy](https://mapy.com), or press **+ GPX**.
3. Download the map region that BandNav suggests. This is needed once for each region.
4. Look through the preview and press **Send**.
5. Choose the watchface on the band and wait for the GPS outside.

Every step in detail: **[Guide](docs/guide.md)**

## Questions

**Does it work on the Band 8, 9, 10 or another band?**
It is tested only on the Smart Band 9 Pro. The 10 Pro is likely to work and the 8 Pro may work, see [Compatibility](#compatibility). The normal Band 8, 9 and 10 do not work: they have another screen and no GPS of their own.

**Do I need the phone on the hike?**
No. The map, the route and the forecast are inside the watchface.

**Does it vibrate before a turn?**
Yes, while the band's screen is on. The band does not let a watchface vibrate with the screen off. If the phone stays connected through direct sending, BandNav can wake the band before a turn. This part is experimental.

**How much battery does it use?**
In the only measurement so far, a one-hour walk with GPS always on took 5 % (98 % to 93 %). With "Screen on only" the GPS sleeps with the screen.

**Can I use Mi Fitness as well?**
Yes, but not at the same moment: only one app can be connected to the band. Disconnect Mi Fitness while you send a route.

**Does it record my hike?**
No. Use the workout mode of the band for that.

**How long can a route be?**
About 60 km. BandNav zooms the map out as much as a long route needs. From about 30 km there is only room for the map with north up. Split longer routes into days.

**Can it plan a route?**
No. Plan it in any app that exports GPX.

**Can it harm my band?**
The risk is small but not zero. While BandNav was being developed, a test watchface froze the band. It was removed and the band works. The feature that caused it is not in BandNav, and after a failed start the watchface opens a plain clock first. See [If something goes wrong](docs/guide.md#if-something-goes-wrong). You use BandNav at your own risk.

## Privacy

- Routes stay on your phone.
- The map server (Geofabrik) sees which region you download.
- The weather service sees one place, rounded to about a kilometre.
- The band key is stored encrypted on the phone and is used only to log in to the band.

## Build

You need Java 17 or newer and Android SDK 36.

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleDebug
```

The tests compare the app with the watchface scripts on an example route. Its data is downloaded and made by a script, about 110 MB:

```bash
pip install osmium
bash demo/prepare.sh
./gradlew test
```

The tests also need Lua 5.4, ImageMagick and `rsvg-convert`.

| Folder | Content |
|---|---|
| `app/` | The Android app: screens, downloads, weather, connection to the band |
| `core/` | GPX, map regions, route, drawing, watchface file. No Android code |
| `watchface/` | What runs on the band, in Lua, with its icons, tests and tools |
| `demo/` | Example routes in the Czech mountains and in Prague |
| `docs/` | The guide and pictures |

## Help

Bug reports are welcome, best with the region, the length of the route and the versions of the app and of the band. **Do not post your band key.** A GPX file shows where you walk, so share one only if you are fine with that.

## Support the project

BandNav is free and stays free. If it got you to the hut before dark, you can support it here:

[![Buy me a coffee](https://img.buymeacoffee.com/button-api/?text=Buy%20me%20a%20coffee&emoji=&slug=x86demon&button_colour=FFDD00&font_colour=000000&font_family=Cookie&outline_colour=000000&coffee_colour=ffffff)](https://buymeacoffee.com/x86demon)

Or through [GitHub Sponsors](https://github.com/sponsors/x86demon).

## Licence and credits

BandNav is licensed under the [GNU AGPL 3.0](LICENSE). The connection to the band was written after studying [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge), which has the same licence. Many thanks to its authors.

Map data © OpenStreetMap contributors, ODbL. All sources: [NOTICE](NOTICE.md).

BandNav is not connected with Xiaomi. Xiaomi and Smart Band are names of their owner.
