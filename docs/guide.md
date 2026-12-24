# Guide

- [1. Install the app](#1-install-the-app)
- [2. Get the key of your band](#2-get-the-key-of-your-band)
- [3. Choose how to send](#3-choose-how-to-send)
- [4. Make a route](#4-make-a-route)
- [5. Send it to the band](#5-send-it-to-the-band)
- [6. On the hike](#6-on-the-hike)
- [If something goes wrong](#if-something-goes-wrong)

## 1. Install the app

1. Download the APK from the Releases page of this repository.
2. Open it. Android asks you to allow installing from this source.
3. Google Play Protect may warn you, because the app does not come from the Play Store. Install it only if you trust this repository, or build it yourself.

## 2. Get the key of your band

The band talks only to an app that knows its key. Mi Fitness creates the key when you pair the band for the first time.

1. Pair the band with **Mi Fitness** as usual.
2. Get the key. The Gadgetbridge page [Xiaomi and Huami server pairing](https://gadgetbridge.org/basics/pairing/huami-xiaomi-server/) describes the ways. For a band paired with Mi Fitness these two apply:
   - **Xiaomi Cloud Tokens Extractor**, a tool on the computer. You enter your Xiaomi account in it, so read about it first and decide if you trust it.
   - **The log files of Mi Fitness.** The key may be written there. This does not work with every version.
3. The key has 32 characters, 0-9 and a-f. Keep it private: with it another app can control your band.

**Do not unpair the band in Mi Fitness and do not reset it.** Both make the key invalid.

## 3. Choose how to send

| | Gadgetbridge | Directly from BandNav |
|---|---|---|
| State | The normal way | Experimental |
| Extra app | Yes | No |
| Several routes at once | No | Yes |
| Phone can wake the band before a turn | No | Yes |

**Gadgetbridge:** install it from [F-Droid](https://f-droid.org/app/nodomain.freeyourgadget.gadgetbridge), add the band there and enter the key. The Gadgetbridge page asks for `0x` in front of it.

**Directly:** in BandNav open **Settings**, go to **Experimental**, switch on **Send without Gadgetbridge** and enter the key at **Band key**.

Only one app can be connected to the band. Before you send, stop Mi Fitness: in the Android settings open **Apps**, choose Mi Fitness and press **Force stop**. When you send directly, also disconnect the band in Gadgetbridge.

## 4. Make a route

1. Plan a route in an app that exports GPX. In Mapy: plan the route, then share or export it as GPX.
2. Share the file to BandNav, or press **+ GPX** in BandNav.
3. The first time in a region BandNav offers to download its map. Use Wi-Fi: a region can have some hundred megabytes. BandNav keeps about a third of it.
4. Drag the arrow along the route and look at the screens of the band in the preview.

Then change what you like:

| Tile | What it does |
|---|---|
| **Look** | Colour scheme, streams, forest, buildings, other trails |
| **Map direction** | The map turns with the route, stays north up, or both |
| **Marks** | What is drawn on the map. Favourites, such as the name of a shop, come first |
| **Places to eat** | A list along the route. Ticked places are shown on the band |
| **Screens** | Which screens the watchface has |
| **On start** | GPS, vibration and the stored forecast |

**Save** keeps the route in the app without sending it.

**Long routes.** The band opens only a limited number of map pictures in one watchface. BandNav counts them and fits the map to the route:

1. Up to about 18 km the map has its closest zoom.
2. On a longer route the map is zoomed out, just as much as needed. With one map direction instead of both it stays closer.
3. From about 30 km there is no room for both maps. BandNav keeps the one with north up and warns you. You can still choose "Follows route" if it fits.
4. From about 60 km BandNav asks you to split the route.

The exact length depends on the shape of the route. A watchface with many pictures opens slowly.

If BandNav says "This is a large watchface", a shorter route or fewer layers make it smaller. The largest one tried on a real band has 1.6 MB.

## 5. Send it to the band

1. Press the send button on the route.
2. With Gadgetbridge: its installer opens. Press **Install** there and wait until it is done.
3. On the band, touch and hold the watchface, then choose the new one.

To send several routes with direct sending, touch and hold a route in the list, tick the others and press **Send**.

After direct sending you can press **Stay connected**. Then the band vibrates at turns even with its screen off. BandNav uses the GPS of the phone for this, needs the precise location, and Mi Fitness has to stay stopped. Press **Disconnect** if you do not need it: the band navigates alone.

Send on the day of the hike if you can. The forecast is stored at that moment, and the band cannot refresh it alone.

## 6. On the hike

1. Set the screen-on time of the band to 30 seconds. 10 seconds is too short to look at a map.
2. Choose the BandNav watchface outside and wait for the GPS.
3. Tap the screen to go to the next one: **Map, Overview, Ahead, Trip, Settings**.
4. On the map, tap the bottom line to see the climb.

The bottom line of the map shows the next place, the street, or a place you chose with a yellow arrow that points to it.

If you leave the route, the band shows the direction back to it.

**GPS "Always on"** knows your position at once and counts the walked distance. **"Screen on only"** saves battery, but needs a moment to find the position each time.

## If something goes wrong

**The band is not found.** Another app holds it. Disconnect Mi Fitness and Gadgetbridge, then try again.

**The key is refused.** The band was unpaired or reset, so there is a new key. Get it again.

**There are no shops or places to eat.** The map was downloaded with an older version of BandNav. Update the region in **Maps**.

**The screen of the band stays black.** Touch and hold the screen, choose another watchface and delete the black one. Then open an issue with the route length and the size of the watchface.

**The watchface shows a plain clock.** The last start did not finish. Tap to open the map again. If this repeats, make the watchface smaller and open an issue.

**The band does not react at all.** This happened once in development, with a test that is not part of BandNav.

1. Connect the band to its charger and disconnect it, 10 times within about 5 seconds. This forces a restart.
2. Directly after the restart, delete the watchface from the phone. In development this worked with an app connected right after the restart. It was not tried with Gadgetbridge or Mi Fitness.
3. Open an issue with the route length and the size of the watchface.
