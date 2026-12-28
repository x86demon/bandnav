# BandNav

**Hiking navigation for the Xiaomi Smart Band 9 Pro. No phone and no internet needed on the trail.**

Give BandNav a GPX route. It draws a map around it and turns it into a watchface. On the hike, the band uses its own GPS to show where you are, the next turn and what is ahead.

Free and open source. No account, no ads, no tracking.

[☕ Buy me a coffee](https://buymeacoffee.com/x86demon) · [♥ Sponsor on GitHub](https://github.com/sponsors/x86demon)

![The map on the band, dark and light](docs/images/hero.png)

## Features

**On the band**

- Trail map that turns with you, or stays north up
- Next turn, trail colours, distance left and arrival time
- Overview of the whole route
- What is ahead: turns, huts, water, peaks and the places you chose
- Climb left, sunset and the weather forecast
- In a city: street names, landmarks and an arrow to the café you picked
- Vibration before turns while the screen is on

![The five screens](docs/images/screens.png)

**In the app**

- Preview of the whole route: drag the arrow and see what the band will show at every place
- Ten colour schemes, dark and light
- You choose what is on the map: huts, water, viewpoints, castles, museums, shops, stations and more
- Places to eat along the route, with opening hours
- Several routes prepared at home, ready to send

![The app, dark and light](docs/images/app.png)

## Get started

You need a Smart Band 9 Pro, a phone with Android 12 or newer, [Gadgetbridge](https://gadgetbridge.org), and the [key of your band](docs/guide.md#2-get-the-key-of-your-band).

1. Install the APK from [Releases](../../releases).
2. Share a GPX file to BandNav, for example from [Mapy](https://mapy.com).
3. Download the map region that BandNav suggests.
4. Check the preview and send the watchface to the band.
5. Choose the watchface on the band and go.

**Documentation**

- [Guide](docs/guide.md): install, connect the band, send a route, solve problems
- [The app](docs/app.md): preview, map styles, marks, places to eat, routes
- [The watchface](docs/band.md): every screen of the band explained

> You are reading about the test version 0.10. It adds Hike together and first watchfaces for other bands and watches, which nobody has tried on a real device yet. See its [release page](https://github.com/x86demon/bandnav/releases/tag/v0.10-test).

> BandNav is an early version. In the mountains, always carry a second way to navigate.

## Compatibility

| Band | Status |
|---|---|
| Smart Band **9 Pro** | Supported |
| Smart Band **10 Pro** | Not tested, likely to work |
| Smart Band **8 Pro** | Not tested, may work |
| Other bands and watches | Not supported |

All three Pro bands have the same screen size and their own GPS. If you try BandNav on an 8 Pro or 10 Pro, start with a short route, keep another watchface on the band, and [share your result](../../issues).

## Questions

**Do I need the phone on the hike?**
No. The map, the route and the forecast are inside the watchface.

**How long can a route be?**
Up to about 60 km. The map zooms out on longer routes, and from about 30 km it stays north up.

**How much battery does it use?**
About 5 % an hour with GPS always on. To save battery, let the GPS sleep with the screen.

**Does it vibrate before a turn?**
Yes, while the screen is on. With the phone connected, BandNav can also wake the band before a turn (experimental).

**Can I keep Mi Fitness?**
Yes. Only one app can be connected to the band at a time, so disconnect Mi Fitness while you send a route.

**Does it plan routes or record hikes?**
No. Plan the route in any app that exports GPX. To record the hike, use an app on your phone: in workout mode the band shows its own screen instead of the watchface.

**Is it safe for my band?**
BandNav only adds a watchface, and you can delete it at any time. A faulty watchface can freeze a band until it is restarted. The guide shows [what to do then](docs/guide.md#if-something-goes-wrong). You use BandNav at your own risk.

## Privacy

- Routes stay on your phone.
- The map server (Geofabrik) sees which region you download.
- The weather service sees one place, rounded to about a kilometre.
- The band key is stored encrypted on the phone and is used only to log in to the band.
- Hike together sends your place to phones nearby by Bluetooth, encrypted for your group. There is no server. Somebody close by can notice the signal, but not read your place or name. Its mark changes every 15 minutes, which makes it hard to follow you by it.
- The camera is used only while you scan an invitation. No picture is kept.
- An invitation link contains the route and the key of the group. Send it only to the people you hike with.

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

Bug reports are welcome. Please add the versions of the app and the band, the map region and the length of the route. **Never post your band key.** A GPX file shows where you walk, so share one only if you are fine with that.

## Support the project

BandNav is free and stays free. If it got you to the hut before dark, you can support it here:

[![Buy me a coffee](https://img.buymeacoffee.com/button-api/?text=Buy%20me%20a%20coffee&emoji=&slug=x86demon&button_colour=FFDD00&font_colour=000000&font_family=Cookie&outline_colour=000000&coffee_colour=ffffff)](https://buymeacoffee.com/x86demon)

Or through [GitHub Sponsors](https://github.com/sponsors/x86demon).

## Licence and credits

BandNav is licensed under the [GNU AGPL 3.0](LICENSE). The connection to the band was written after studying [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge), which has the same licence. Many thanks to its authors.

Map data © OpenStreetMap contributors, ODbL. All sources: [NOTICE](NOTICE.md).

BandNav is not connected with Xiaomi. Xiaomi and Smart Band are names of their owner.
