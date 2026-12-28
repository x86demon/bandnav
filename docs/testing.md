# Test BandNav on your band or watch

You can help if you have a **Smart Band 9, 10, 11 or 10 Pro**, or a **Redmi Watch 4 or 6**. BandNav makes watchfaces for them, but nobody has tried those on a real device yet. They may have mistakes or freeze the device, so please read [If the device freezes](#if-the-device-freezes) first.

You need a phone with Android 12 or newer and about half an hour at home. After that comes a short walk.

- [1. Install](#1-install)
- [2. Set up the connection](#2-set-up-the-connection)
- [3. Send a route](#3-send-a-route)
- [4. Look at the watchface](#4-look-at-the-watchface)
- [5. Try it at home](#5-try-it-at-home)
- [6. Take a short walk](#6-take-a-short-walk)
- [If the device freezes](#if-the-device-freezes)
- [Tell me how it went](#tell-me-how-it-went)

## 1. Install

1. Download `BandNav-0.10-test.apk` from the [0.10 test release](https://github.com/x86demon/bandnav/releases/tag/v0.10-test) and open it on the phone.
2. Get the key of your device. The [guide](guide.md#2-get-the-key-of-your-band) shows how.

**Keep the key to yourself.** Nobody needs it for this test, and it must not be in your report. Do not unpair the device in Mi Fitness and do not reset it, or you get a new key.

## 2. Set up the connection

1. Open **Settings** in BandNav and go down to **Band or watch**.
2. At **Send with** choose **BandNav**.
3. Under **Paired with this phone** tap your device. If you see **Show paired devices**, tap that first and allow **Nearby devices**.
4. Enter the key and press **Save**.
5. In the Android settings, **Force stop** Mi Fitness and Gadgetbridge. The device talks to only one app at a time.

![Settings: Send with BandNav, the paired devices, and the key](images/test-setup.png)

## 3. Send a route

1. Keep a normal watchface on the device, so you can go back to it.
2. Plan a short route near you in an app that exports GPX, for example [Mapy](https://mapy.com). Do not start it right at your home: it will be visible in your photos.
3. Share the GPX file to BandNav, or press **+ GPX**. BandNav offers to download the map of the region. Use Wi-Fi.
4. Choose your device when BandNav asks. You can change it later with the first button above the preview.
5. Press **Send to** and wait until it is done.

![Choose your device, then send the route](images/test-send.png)

## 4. Look at the watchface

Open the watchface on the device. The first time it waits for a tap, then it shows the map. Tap to go through the screens.

It should look like the preview in the app:

![The map on Smart Band 9, Smart Band 10 or 11, Redmi Watch 4 and Redmi Watch 6](images/test-looks.png)

Is everything there? Look for cut text, empty places and slow drawing, and take photos.

## 5. Try it at home

*Not for the Smart Band 10 Pro. It has its own GPS, so go on with the walk.*

1. In BandNav press **Start hike** at your route.
2. Leave **Broadcast GPS** on and press **Demo walk**. BandNav now walks the route by itself.
3. Watch the map on the device. The arrow should move. It gets a new place about every 30 seconds, so give it a minute or two.
4. Press **End hike**.

![Start hike with Broadcast GPS, and the hike on the phone](images/test-hike.png)

During a hike the weather on the device shows wrong numbers. That is normal: BandNav sends your place this way.

## 6. Take a short walk

If it works at home, press **Start hike** again, this time with the yellow button, and walk for 10 to 15 minutes. Keep the phone with you.

With the Smart Band 10 Pro you do not need the phone: open the watchface outside and wait for the GPS.

- Is your place on the map right?
- Are the turns and distances right?
- Does the connection stay?

BandNav is a test version. Do not rely on it to find your way.

## If the device freezes

1. Restart it.
2. The watchface then shows only a clock. **Do not tap it.** Touch and hold the screen and choose another watchface.
3. Delete the BandNav watchface, and please tell me what you did before it froze.

## Tell me how it went

Write in the [issues](https://github.com/x86demon/bandnav/issues):

- your model and its firmware version
- the BandNav build, from **Settings**, **About BandNav**
- what worked and what did not
- photos of the screens, most of all of what looks wrong

"Everything works" is a useful answer too. Thank you!
