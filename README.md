# BandNav

**Hiking navigation for Xiaomi Smart Bands and Redmi Watches. The map, the route and the next turn are on your wrist.**

Give BandNav a GPX route. It draws a map around it and turns it into a watchface. On the hike you see where you are, the next turn and what is ahead. The Smart Band 9 Pro and the Redmi Watch 4 use their own GPS, so they need no phone and no internet on the trail.

Free and open source. No account, no ads, no tracking.

[☕ Buy me a coffee](https://buymeacoffee.com/x86demon) · [♥ Sponsor on GitHub](https://github.com/sponsors/x86demon)

![The map on a Smart Band 9 Pro and on a Redmi Watch 4](docs/images/hero.png)

## Features

**On your wrist**

- Trail map that turns with you, or stays north up
- Next turn, trail colours, distance left and arrival time
- Overview of the whole route
- What is ahead: turns, huts, water, peaks and the places you chose
- Climb left, daylight, and when the rain comes
- In a city: street names, landmarks and an arrow to the café you picked
- Vibration before turns

![The six screens](docs/images/screens.png)

**On the phone**

- Preview of the whole route: drag the arrow and see what you will see at every place
- Ten colour schemes, dark and light
- You choose what is on the map: huts, water, viewpoints, castles, museums, shops, stations and more
- Places to eat along the route, with opening hours
- Several routes prepared at home, ready to send
- **Start hike:** the map and the next turn on the phone too
- **Hike together:** friends see each other on the map, by Bluetooth and without internet
- Weather for the weather app of your band or watch, with sunrise, sunset, UV and air quality

![The app: routes, one route, places to eat, and the hike](docs/images/app.png)

## Get started

You need one of the [devices below](#compatibility), a phone with Android 12 or newer, and the [key of your device](docs/guide.md#2-get-the-key-of-your-band).

1. Install the APK from [Releases](../../releases/latest).
2. Connect your band or watch in **Devices**.
3. Share a GPX file to BandNav, for example from [Mapy](https://mapy.com).
4. Download the map region that BandNav suggests.
5. Check the preview and send the watchface.
6. Choose the watchface on the band or watch and go.

**Documentation**

- [Guide](docs/guide.md): install, connect, send a route, solve problems
- [The app](docs/app.md): preview, map styles, marks, places to eat, devices, weather
- [The watchface](docs/band.md): every screen explained
- [Test your device](docs/testing.md): for the devices that nobody has tried yet

> BandNav is an early version. In the mountains, always carry a second way to navigate.

## Compatibility

![The map on every supported device](docs/images/devices.png)

| Device | GPS | State |
|---|---|---|
| Smart Band **9 Pro** | Its own | Works, used on real hikes |
| Redmi Watch **4** | Its own | GPS, compass and vibration work on a real watch. No long hike yet |
| Smart Band **10 Pro** | Its own | Not tested, likely to work |
| Smart Band **9**, **10**, **11** | From the phone | Not tested |
| Redmi Watch **6** | From the phone | Not tested |
| Others | | Not supported |

**From the phone** means that the phone has to come along: BandNav sends its position to the device.

Do you have a device that is not tested? Please [try it](docs/testing.md) and tell me how it goes.

## Questions

**Do I need the phone on the hike?**
Not with the Smart Band 9 Pro, 10 Pro and the Redmi Watch 4. The map, the route and the forecast are inside the watchface, and the GPS is in the device. The other devices need the phone for the position.

**How long can a route be?**
Up to about 60 km. The map zooms out on longer routes, and from about 30 km it stays north up.

**How much battery does it use?**
The Smart Band 9 Pro needs about 5 % an hour with GPS always on. To save battery, let the GPS sleep with the screen. The Redmi Watch 4 is not measured yet, so charge it before a long hike.

**Does it vibrate before a turn?**
Yes, while the screen is on. The Redmi Watch 4 can do it with a dark screen too. For the Smart Band 9 Pro, a connected phone can wake it before a turn.

**Can I keep Mi Fitness?**
Yes. Only one app can be connected at a time, so stop Mi Fitness while you send a route.

**Do I need Gadgetbridge?**
No. BandNav connects by itself. If you already use [Gadgetbridge](https://gadgetbridge.org), it can install the routes instead.

**Does it plan routes or record hikes?**
No. Plan the route in any app that exports GPX. To record the hike, use an app on your phone: in workout mode the device shows its own screen instead of the watchface.

**Is it safe for my device?**
BandNav only adds a watchface, and you can delete it at any time. A faulty watchface can freeze a band or watch until it is restarted. The guide shows [what to do then](docs/guide.md#if-something-goes-wrong). You use BandNav at your own risk.

## Privacy

- Routes stay on your phone.
- The map server (Geofabrik) sees which region you download.
- The weather and air quality services see one place, rounded to about a kilometre.
- The key of your device is stored encrypted on the phone and is used only to log in to the device. The app shows it only after the screen lock.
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
| `watchface/` | What runs on the band or watch, in Lua, with its icons, tests and tools |
| `demo/` | Example routes in the Czech mountains and in Prague |
| `docs/` | The guide and pictures |

## Help

Bug reports are welcome. Please add your device, its firmware version, the build of BandNav, the map region and the length of the route. **Never post your key.** A GPX file shows where you walk, so share one only if you are fine with that.

## Support the project

BandNav is free and stays free. If it got you to the hut before dark, you can support it here:

[![Buy me a coffee](https://img.buymeacoffee.com/button-api/?text=Buy%20me%20a%20coffee&emoji=&slug=x86demon&button_colour=FFDD00&font_colour=000000&font_family=Cookie&outline_colour=000000&coffee_colour=ffffff)](https://buymeacoffee.com/x86demon)

Or through [GitHub Sponsors](https://github.com/sponsors/x86demon).

## Licence and credits

BandNav is licensed under the [GNU AGPL 3.0](LICENSE). The connection to the band was written after studying [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge), which has the same licence. Many thanks to its authors.

Map data © OpenStreetMap contributors, ODbL. All sources: [NOTICE](NOTICE.md).

BandNav is not connected with Xiaomi. Xiaomi, Redmi and Smart Band are names of their owner.
