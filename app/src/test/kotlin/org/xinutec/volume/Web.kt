package org.xinutec.volume

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/** One answer per connection, each on its own thread, so a slow one holds up no other. */
internal class Web(
    private val answer: (method: String, path: String) -> Pair<Int, String>,
) {
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val threads = Executors.newCachedThreadPool()
    val port get() = socket.localPort

    fun start() =
        threads.execute {
            while (true) {
                val c = runCatching { socket.accept() }.getOrNull() ?: break
                threads.execute { c.use(::serve) }
            }
        }

    private fun serve(c: Socket) {
        val input = c.getInputStream().bufferedReader()
        val (method, path) = (input.readLine() ?: return).split(" ")
        val head = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.toList()
        val length = head.firstOrNull { it.startsWith("Content-Length:", true) }
        repeat(length?.substringAfter(":")?.trim()?.toInt() ?: 0) { val _ = input.read() }
        val (status, body) = answer(method, path)
        val headers = "Content-Length: ${body.length}\r\nConnection: close\r\n"
        c.getOutputStream().write("HTTP/1.1 $status x\r\n$headers\r\n$body".toByteArray())
    }

    fun stop() {
        socket.close()
        threads.shutdownNow()
    }
}
