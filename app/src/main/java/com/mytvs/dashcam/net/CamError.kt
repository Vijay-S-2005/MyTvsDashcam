package com.mytvs.dashcam.net

import java.io.IOException

/**
 * Failures phrased for the person holding the phone, not for a stack trace.
 *
 * The firmware answers with HTTP 200 and a `SvrFuncResult="-NNNN"` body instead of a status code,
 * and the same code means different things depending on what was asked — `-2222` is "parameter not
 * supported" for a settings read but "not while recording" for a file listing. Call sites decide,
 * which is why the constructors are explicit rather than a single code-to-message table.
 */
sealed class CamError(message: String, val retryable: Boolean) : IOException(message) {

    /** Non-null form of [message], since every subclass supplies one. */
    val text: String get() = message ?: FALLBACK

    class NoWifi : CamError(
        "Not connected to the camera's Wi-Fi. Join the MYTVS_… network, then try again.", true)

    class Unreachable(ip: String) : CamError(
        "No answer from the camera at $ip. Move closer, or power-cycle the camera.", true)

    class Timeout : CamError(
        "The camera stopped responding. It may be busy writing to the card.", true)

    class Http(code: Int) : CamError("The camera returned HTTP $code.", code >= 500)

    class Busy : CamError(
        "The camera won't share the file list while it's recording. Recording pauses automatically " +
            "on the Files tab — try again in a moment.", true)

    class Unsupported(what: String) : CamError(
        "This camera's firmware doesn't support $what.", false)

    class Rejected(what: String) : CamError(
        "The camera rejected $what. It may not be changeable on this firmware.", false)

    class Firmware(code: Int) : CamError(
        "The camera reported error $code.", false)

    class DeleteRefused : CamError(
        "The camera kept that recording — it's still on the card. Locked (emergency) clips can " +
            "often only be removed from the camera's own screen, and a camera that has stopped " +
            "acting on commands needs to be switched off and on again.", false)

    /** The firmware answers "Success" but acts on nothing — seen after repeated stop/start cycles. */
    class Wedged : CamError(
        "The camera is answering but has stopped acting on commands. Switch it off and on again " +
            "(or unplug it for a few seconds), then reconnect.", true)

    class NoSpace(neededMb: Long, freeMb: Long) : CamError(
        "Not enough room on the phone: about $neededMb MB needed, $freeMb MB free.", false)

    class NoSdCard : CamError(
        "No SD card detected in the camera. Insert one and format it from Settings.", false)
}

private const val FALLBACK = "Something went wrong talking to the camera."

/** The `SvrFuncResult` code in a CGI response, or null when the call succeeded. */
internal fun cgiErrorCode(body: String): Int? =
    Regex("""SvrFuncResult="(-?\d+)"""").find(body)?.groupValues?.get(1)?.toIntOrNull()

/** Anything thrown anywhere, reduced to one sentence worth showing on screen. */
fun Throwable.userText(): String = when (this) {
    is CamError -> text
    else -> message?.takeIf { it.isNotBlank() } ?: FALLBACK
}
