package com.mytvs.dashcam.net

/** Parses thttpd CGI responses of the form: var name="value"; (one per line). */
object CgiParse {
    private val re = Regex("""var\s+([A-Za-z0-9_]+)\s*=\s*"([^"]*)"\s*;?""")

    fun vars(body: String): Map<String, String> =
        re.findAll(body).associate { it.groupValues[1] to it.groupValues[2] }
}
