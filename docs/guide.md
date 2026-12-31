# Guide

- [Which devices work](#which-devices-work)
- [1. Install the app](#1-install-the-app)
- [2. Get the key of your band](#2-get-the-key-of-your-band)
- [3. Connect your band or watch](#3-connect-your-band-or-watch)
- [4. Make a route](#4-make-a-route)
- [5. Send it](#5-send-it)
- [6. On the hike](#6-on-the-hike)
- [Hike together](#hike-together)
- [If something goes wrong](#if-something-goes-wrong)

## Which devices work

| Device | GPS | State |
|---|---|---|
| Smart Band 9 Pro | Its own | Works, used on real hikes |
| Redmi Watch 4 | Its own | GPS, compass and vibration work on a real watch. No long hike yet |
| Smart Band 10 Pro | Its own | Not tested |
| Smart Band 9, 10 and 11 | From the phone | Not tested |
| Redmi Watch 6 | From the phone | Not tested |

**Its own** means that you can leave the phone in the backpack, or at home. **From the phone** means that BandNav sends the place of the phone to the device, so the phone has to come along.

If your device is not tested yet, start with [Test BandNav on your band or watch](testing.md).

## 1. Install the app

1. Download the APK from [Releases](https://github.com/x86demon/bandnav/releases/latest). You need Android 12 or newer.
2. Open it. Android asks you to allow installing from this source.
3. Google Play Protect may warn you, because the app does not come from the Play Store. Install it only if you trust this repository, or build it yourself.

## 2. Get the key of your band

Bands and watches talk only to an app that knows their key. Mi Fitness creates the key when you pair the device for the first time.

1. Pair the device with **Mi Fitness** as usual.
2. Get the key. The Gadgetbridge page [Xiaomi and Huami server pairing](https://gadgetbridge.org/basics/pairing/huami-xiaomi-server/) describes the ways. For a device paired with Mi Fitness these two apply:
   - **Xiaomi Cloud Tokens Extractor**, a tool on the computer. You enter your Xiaomi account in it, so read about it first and decide if you trust it.
   - **The log files of Mi Fitness.** The key may be written there. This does not work with every version.
3. The key has 32 characters, 0-9 and a-f. Keep it private: with it another app can control your device.

**Do not unpair the device in Mi Fitness and do not reset it.** Both make the key invalid.

## 3. Connect your band or watch

Only one app can be connected to the device at a time. Before you start, stop Mi Fitness: in the Android settings open **Apps**, choose Mi Fitness and press **Force stop**. If you use Gadgetbridge, disconnect the device there.

1. In BandNav open **Devices** and press **Find**.
2. Press **Connect** beside your device. If the phone and the device ask, accept the pairing on both.
3. Paste the key and press **Connect**. You do this once, the key stays encrypted on the phone.

![Find the device, enter its key, and the list of devices](images/app-devices.png)

**Your device is not in the list?** On the band or watch choose **Pair new phone**, then search again. Do not reset it. On one Redmi Watch 4, pairing it with Mi Fitness again this way did reset the watch and gave it a new key.

### With Gadgetbridge instead

If you already use [Gadgetbridge](https://gadgetbridge.org), it can install the routes: in BandNav open **Settings**, **Send with**, and choose Gadgetbridge.

| | BandNav | Gadgetbridge |
|---|---|---|
| Extra app | No | Yes |
| Several routes at once | Yes | No |
| Phone GPS for devices without their own | Yes | No |
| Phone can wake the band before a turn | Yes | No |

## 4. Make a route

1. Plan a route in an app that exports GPX. In [Mapy](https://mapy.com): plan the route, then share or export it as GPX.
2. Share the file to BandNav, or press **Add** in BandNav and choose **Route from GPX**.
3. The first time in a region BandNav offers to download its map. Use Wi-Fi: a region can have some hundred megabytes. BandNav keeps about a third of it.
4. Check the device above the preview. The watchface is made for its screen.
5. Drag the arrow along the coloured line. The preview shows what you will see at every place of the route.

![The preview at three places of the route](images/app-preview.png)

Then change what you like. [The app](app.md) shows every choice with pictures.

| Tile | What it does |
|---|---|
| **Look** | Colour scheme, streams, forest, buildings, other trails |
| **Map direction** | The map turns with the route, stays north up, or both |
| **Marks** | What is drawn on the map. Favourites, such as the name of a shop, come first |
| **Places to eat** | A list along the route. Ticked places are shown on the band |
| **Screens** | Which screens the watchface has |
| **On start** or **GPS** | GPS, vibration and the stored forecast |

**Save** keeps the route in the app without sending it.

**Long routes.** A watchface has room for a limited amount of map, so BandNav fits the map to the route. On the Smart Band 9 Pro:

| Length, about | Map |
|---|---|
| Up to 18 km | Closest zoom |
| 18 to 30 km | Zoomed out as much as needed. With one map direction it stays closer |
| 30 to 60 km | North up only. You can choose "Follows route" if it fits |
| Over 60 km | Too long: split the route |

The Redmi watches get both maps when they fit without zooming out. If not, BandNav takes the one that follows the route and says **Route too long for both maps**.

The watchface of a long route takes longer to open. If BandNav says "This is a large watchface", a shorter route or fewer layers make it smaller.

## 5. Send it

1. Press the send button on the route.
2. With Gadgetbridge its installer opens. Press **Install** there and wait until it is done.
3. On the band or watch, touch and hold the watchface, then choose the new one.

To send several routes, touch and hold a route in the list, tick the others and press **Send**. This needs the direct connection.

Send on the day of the hike if you can. The forecast is stored at that moment, and the band cannot refresh it alone.

**After an update of BandNav,** send your routes again to get the new watchface. For the Redmi Watch 4 also open the route once before you send it.

## 6. On the hike

1. Set the screen-on time of the device to 30 seconds. 10 seconds is too short to look at a map.
2. **Redmi Watch 4:** if the watch was restarted, open its Compass app and draw a figure 8 with your wrist until it shows the direction.
3. **Device without its own GPS:** connect it in **Devices**, then press **Start hike** at your route. Keep the phone with you.
4. Choose the BandNav watchface outside and wait for the GPS.
5. Tap the screen to go to the next one. [The watchface](band.md) explains each of them.

If you leave the route, the band shows the direction back to it.

**Start hike** works with every device, and without one too. The phone then shows the map, your place and the next turn.

![Start hike, the map, an invitation, and friends on the way](images/app-hike.png)

**Phone and band connected.** The Smart Band 9 Pro vibrates only while its screen is on. If it stays connected to BandNav during the hike, the phone wakes it before a turn. The Redmi Watch 4 can vibrate with a dark screen by itself.

**Weather numbers look wrong during a hike?** That is normal when the phone sends its GPS: the place travels inside the weather message. The right weather comes back when the hike ends.

## Hike together

Friends on the same route see each other on the map, by Bluetooth and without internet. They need BandNav on an Android phone, but no band.

1. Press **Start hike**, switch on **Hike together** and enter your name.
2. Press **Start and invite**. Your friends scan the code with the button at the top of **Routes**, or you send them the link. The route comes with it.
3. When a friend has been out of reach for 3 minutes, a connected band vibrates once and shows a numbered dot at their last place.

Bluetooth reaches roughly 50 to 100 m in the open and less in a forest. Some phones pause it with the screen off. Do not use it as a safety device.

## If something goes wrong

**The device is not found, or does not connect.** Another app holds it. Stop Mi Fitness, disconnect Gadgetbridge, then try again.

**The key is refused.** The device was unpaired or reset, so there is a new key. Get it again.

**The GPS takes long.** Go outside, away from walls. If the device was not connected to Mi Fitness for a week or more, connect it once: that refreshes its satellite data. For the Redmi Watch 4, open it in **Devices** and press **Refresh** at **GPS of the watch**, so that it starts from the position of the phone.

**Redmi Watch 4: the arrow points the wrong way.** Its compass has to be calibrated after every restart of the watch. Open the Compass app on the watch, draw a figure 8 with your wrist until it shows the direction, then go back to the watchface.

**There are no shops or places to eat.** The map was downloaded with an older version of BandNav. Update the region in **Settings**, **Maps**.

**The screen stays black.** Touch and hold the screen, choose another watchface and delete the black one. Then open an [issue](https://github.com/x86demon/bandnav/issues) with the device, the route length and the size of the watchface.

**The watchface shows a plain clock.** The last start did not finish. Tap to open the map again. If this repeats, make the watchface smaller and open an issue.

**The Smart Band 9 Pro does not react at all.** Force a restart:

1. Connect the band to its charger and disconnect it, 10 times within about 5 seconds.
2. As soon as the band restarts, delete the watchface or choose another one.
3. Open an issue with the route length and the size of the watchface.
