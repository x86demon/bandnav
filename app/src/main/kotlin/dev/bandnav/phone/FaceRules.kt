package dev.bandnav.phone

import dev.bandnav.core.FaceException
import dev.bandnav.core.FacePacker
import dev.bandnav.core.FaceSize

/** A file leaves the app only when it is whole and not too large. Call off the main thread. */
object FaceRules {
    const val DAMAGED = "This watchface file is damaged. Build it again."
    const val TOO_LARGE = "This watchface is too large to send or save. A shorter route or fewer layers help."

    /** Why the file cannot be sent or saved, or null. */
    fun problem(face: ByteArray): String? = if (face.size > FaceSize.MAX) TOO_LARGE else try {
        FacePacker.check(face)
        null
    } catch (e: FaceException) {
        DAMAGED
    }
}
