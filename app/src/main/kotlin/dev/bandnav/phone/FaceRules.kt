package dev.bandnav.phone

import dev.bandnav.core.Device
import dev.bandnav.core.FaceException
import dev.bandnav.core.FacePacker
import dev.bandnav.core.FaceSize

/** A file leaves the app only when it is whole and the band can open it. Call off the main thread. */
object FaceRules {
    const val DAMAGED = "This watchface file is damaged. Build it again."
    const val TOO_LARGE = "This watchface is too large to send or save. A shorter route or fewer layers help."

    const val TOO_MANY = "This watchface has too many map pictures, and the band would stay black. Open the route and send it from there: BandNav then makes a smaller one."
    const val WRONG_DEVICE = "This file was made for another device. Open the route and send it from there: BandNav then builds it again."
    const val TOO_LONG = "This route is too long for the band. Split it into two shorter routes."

    /** Why the file cannot be sent or saved, or null. */
    fun problem(face: ByteArray, device: Device? = null): String? = if (face.size > FaceSize.MAX) TOO_LARGE else try {
        FacePacker.check(face)
        if (FacePacker.count(face) > FaceSize.FILES) TOO_MANY else if (device != null && Device.madeFor(face) != device) WRONG_DEVICE else null
    } catch (e: FaceException) {
        DAMAGED
    }
}
