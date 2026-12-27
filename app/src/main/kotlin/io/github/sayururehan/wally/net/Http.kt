package io.github.sayururehan.wally.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * All of Wally's network access goes through here, and only to these two services. CI fails if
 * networking code appears anywhere else.
 *
 * - GitHub, for new versions.
 * - jsDelivr, for a public table of exchange rates on a given day. The request holds only the date.
 */
object Http {
    private fun allowed(host: String) =
        host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com") || host == "cdn.jsdelivr.net"

    fun open(address: String): HttpURLConnection {
        var url = URL(address)
        repeat(5) {
            if (url.protocol != "https" || !allowed(url.host)) throw IOException("Refused to contact ${url.host}")
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false // Followed by hand, so every host is checked.
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Wally")
            if (c.responseCode !in 301..308 || c.responseCode == 304) return c
            val next = c.getHeaderField("Location")
            c.disconnect()
            url = URL(url, next ?: throw IOException("Bad redirect from ${url.host}"))
        }
        throw IOException("Too many redirects")
    }
}
