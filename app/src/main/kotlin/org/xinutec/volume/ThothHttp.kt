package org.xinutec.volume

import org.xinutec.volume.protocol.ThothReply
import org.xinutec.volume.protocol.ThothTransport
import org.xinutec.volume.protocol.thothOrigin
import java.net.HttpURLConnection
import java.net.URL

/**
 * The HTTP transport for thoth, on `HttpURLConnection`: one LAN appliance, a few
 * endpoints, and `:protocol` already builds the requests.
 *
 * Cleartext: thoth has no TLS or auth; it controls one room's speakers on the LAN. The
 * manifest allows cleartext for this traffic only.
 *
 * @param host read per request, so a changed address applies on the next poll.
 */
class ThothHttp(
    private val host: () -> String,
) : ThothTransport {
    override fun send(method: String, path: String, body: String?): ThothReply {
        val c = URL(thothOrigin(host()) + path).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = method
            // A short connect timeout: off this network the address is usually unroutable, and
            // polls would pile up.
            c.connectTimeout = CONNECT_MS
            // Longer than the connect: `/api/picades` may probe five cabinets over SSH.
            c.readTimeout = READ_MS
            c.useCaches = false
            c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = c.responseCode
            // A non-2xx body is on the error stream (`inputStream` throws); it holds the server's
            // refusal text, which is shown.
            val stream = if (status in 200..299) c.inputStream else c.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            ThothReply(status, text)
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val CONNECT_MS = 1_500
        const val READ_MS = 6_000
    }
}
