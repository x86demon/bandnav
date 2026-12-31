# Test BandNav on your band or watch

You can help if you have one of these:

| Device | What we know | What to test |
|---|---|---|
| Smart Band 10 Pro | Nobody has tried it | Everything |
| Smart Band 9, 10 or 11 | Nobody has tried it | Everything, with the GPS of the phone |
| Redmi Watch 6 | Nobody has tried it | Everything, with the GPS of the phone |
| Redmi Watch 4 | GPS, compass and vibration work on one watch | A real walk, and the battery |

The watchfaces were drawn and checked on a computer. On your device they may have mistakes or freeze it, so please read [If the device freezes](#if-the-device-freezes) first.

You need a phone with Android 12 or newer and about half an hour at home. After that comes a short walk.

- [1. Install and connect](#1-install-and-connect)
- [2. Send a route](#2-send-a-route)
- [3. Look at the watchface](#3-look-at-the-watchface)
- [4. Try it at home](#4-try-it-at-home)
- [5. Take a short walk](#5-take-a-short-walk)
- [If the device freezes](#if-the-device-freezes)
- [Tell me how it went](#tell-me-how-it-went)

## 1. Install and connect

1. Install BandNav from [Releases](https://github.com/x86demon/bandnav/releases/latest). If you have the 0.10 test version, install the new one over it.
2. Get the key of your device. The [guide](guide.md#2-get-the-key-of-your-band) shows how. Do not unpair the device in Mi Fitness and do not reset it, or you get a new key.
3. In the Android settings, **Force stop** Mi Fitness and Gadgetbridge. The device talks to only one app at a time.
4. In BandNav open **Devices**, press **Find**, then **Connect** beside your device, and paste the key.

**Keep the key to yourself.** Nobody needs it for this test, and it must not be in your report.

![Find the device, enter its key, and the list of devices](images/app-devices.png)

## 2. Send a route

1. Keep a normal watchface on the device, so you can go back to it.
2. Plan a short route near you in an app that exports GPX, for example [Mapy](https://mapy.com). Do not start it right at your home: it will be visible in your photos.
3. Share the GPX file to BandNav, or press **Add**. BandNav offers to download the map of the region. Use Wi-Fi.
4. Check that the button above the preview shows your device.
5. Send the route and wait until it is done.

![Choose your device, then send the route](images/test-send.png)

## 3. Look at the watchface

Open the watchface on the device. The first time it waits for a tap, then it shows the map. Tap to go through the screens. [The watchface](band.md) explains each of them.

It should look like the preview in the app:

![The map on every supported device](images/devices.png)

Please check:

- Is everything there? Look for cut text, empty places and things too close to the edge.
- Do all screens open, and does the last one lead back to the map?
- On the 10 Pro and the watches: does a tap on the trail sign or the compass turn the map? The route needs both map directions for this.
- Is it slow, or does the screen flicker?

Photos help a lot, most of all of what looks wrong.

## 4. Try it at home

*For the Smart Band 9, 10, 11 and the Redmi Watch 6. The others have their own GPS, so go on with the walk.*

1. Connect the device in BandNav.
2. Open the menu of your route (three dots) and choose **Demo walk**. BandNav now walks the route by itself.
3. Watch the map on the device. The arrow should move. It gets a new place about every 30 seconds, so give it a minute or two.
4. Pull up the bottom line on the phone and press **End demo**.

![Demo walk in the menu, the demo, and the walk](images/test-hike.png)

During the demo the weather on the device shows wrong numbers. That is normal: BandNav sends the place this way.

## 5. Take a short walk

Walk for 10 to 15 minutes, on a way you know.

- **Smart Band 9, 10, 11 and Redmi Watch 6:** press **Start hike** at your route and keep the phone with you.
- **Smart Band 10 Pro:** open the watchface outside and wait for the GPS. You do not need the phone.
- **Redmi Watch 4:** first open the Compass app of the watch and draw a figure 8 with your wrist. The watch forgets this after every restart. Then open the watchface outside and wait for the GPS. You do not need the phone.

Please check:

- Is your place on the map right?
- Are the turns and distances right?
- Does the connection stay, or how long does the GPS take?
- **Redmi Watch 4:** do you feel a short vibration before a turn, also with a dark screen? How much battery did the walk take?

On the devices that nobody has tried, vibration is off. If the rest works, switch it on in the app with the tile **GPS** or **On start**, send the route again, and tell me if you feel it.

Do not rely on BandNav to find your way during a test.

## If the device freezes

1. Restart it.
2. The watchface then shows only a clock. **Do not tap it.** Touch and hold the screen and choose another watchface.
3. Delete the BandNav watchface, and please tell me what you did before it froze.

If the device vibrates without an end, restart it too.

## Tell me how it went

Write in the [issue for testers](https://github.com/x86demon/bandnav/issues/3):

- your model and its firmware version
- the BandNav build, from **Settings**, **About BandNav**
- what worked and what did not
- photos of the screens, without the place where you live

"Everything works" is a useful answer too. Thank you!
