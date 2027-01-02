package com.winlator.cmod.cli

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Loopback-only HTTP/1.1 server of the switch-gated Termux automation CLI.
 *
 * Protocol (kept in sync with the client in tools/agent/vncli.py and docs/TERMUX_CLI.md):
 *  - Listens only on 127.0.0.1, port 47653 (pref termux_cli_port may override, 1024..65535).
 *  - On service start Download/VNlator/cli.json is written atomically (schema 1, port, token,
 *    package, build, commit, patches, startedAt) and deleted on stop.
 *  - `GET /v1/ping` (no token, no app data) -> HTTP 200 {"ok":true,"result":{"service":
 *    "vnlator-termux-cli","protocol":1,"port":N}}, for connectivity checks only.
 *  - `POST /v1/command` requires header `X-VNCLI-Token: <32 hex chars>` (random 16 bytes,
 *    pref termux_cli_token). Missing/wrong token -> HTTP 403 {"ok":false,"error":"bad token"}.
 *    Body (Content-Length, at most 64 KiB): {"cmd":"<name>","args":{...}}.
 *    Response: HTTP 200 {"ok":true,"result":...} or {"ok":false,"error":"..."}; malformed
 *    JSON/body/too large use HTTP 400/413 with the same error object.
 *  - One request per connection; `Connection: close`. Header reads time out after 10 s;
 *    updates may take longer before the response is written (client should allow >= 120 s).
 *  - Commands and arguments are listed in TermuxCliCore.HELP (also `help`). Mutating commands are
 *    serialised; ping/status/list run on other connection threads and are not blocked by updates
 *    or pulls. Network is used only by updates.wine / updates.wowbox / updates.all (github.com).
 *  - Per-connection errors never stop the server.
 */
class TermuxCliServer(private val context: Context, val port: Int) {
    private val appContext = context.applicationContext
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile private var running = false
    private val workers = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "TermuxCliWorker").apply { isDaemon = true }
    }

    /** Binds 127.0.0.1:[port] and starts accepting; false when the port cannot be bound. */
    fun start(): Boolean {
        if (running) return true
        return try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(InetAddress.getByName(HOST), port), 16)
            serverSocket = socket
            running = true
            acceptThread = Thread({ acceptLoop(socket) }, "TermuxCliAccept").apply {
                isDaemon = true
                start()
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "cannot listen on $HOST:$port: ${e.javaClass.simpleName}")
            try { serverSocket?.close() } catch (ignored: Exception) {}
            serverSocket = null
            false
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (ignored: Exception) {}
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        workers.shutdownNow()
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (running) Log.w(TAG, "accept failed: ${e.javaClass.simpleName}")
                break
            }
            try {
                workers.execute { handleConnection(client) }
            } catch (e: Exception) {
                closeQuietly(client)
                if (!running) break
            }
        }
    }

    private fun handleConnection(socket: Socket) {
        var after: (() -> Unit)? = null
        try {
            socket.soTimeout = REQUEST_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val head = readHead(input)
            if (head == null) {
                sendJson(output, 400, "Bad Request", TermuxCliCore.error("bad request"))
                return
            }
            val lines = head.replace("\r\n", "\n").split("\n")
            val requestParts = lines.firstOrNull().orEmpty().split(" ")
            if (requestParts.size < 3) {
                sendJson(output, 400, "Bad Request", TermuxCliCore.error("bad request line"))
                return
            }
            val method = requestParts[0].uppercase(Locale.ROOT)
            val path = requestParts[1].substringBefore('?')
            val headers = LinkedHashMap<String, String>()
            for (index in 1 until lines.size) {
                val line = lines[index]
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val name = line.substring(0, colon).trim().lowercase(Locale.ROOT)
                val value = line.substring(colon + 1).trim()
                headers[name] = headers[name]?.let { "$it, $value" } ?: value
            }

            if (method == "GET" && path == "/v1/ping") {
                sendJson(output, 200, "OK", TermuxCliCore.ok(linkedMapOf(
                    "service" to TermuxCliCore.SERVICE_ID,
                    "protocol" to TermuxCliCore.PROTOCOL,
                    "port" to port
                )))
                return
            }
            if (method != "POST" || path != "/v1/command") {
                sendJson(output, 404, "Not Found", TermuxCliCore.error("not found: $method $path"))
                return
            }

            val expected = TermuxCli.token(appContext)
            val provided = headers["x-vncli-token"]
            if (!TermuxCli.constantTimeEquals(expected, provided)) {
                sendJson(output, 403, "Forbidden", TermuxCliCore.error("bad token"))
                return
            }

            val rawLength = headers["content-length"]
            val contentLength = if (rawLength == null) 0L else rawLength.toLongOrNull() ?: -1L
            if (contentLength < 0) {
                sendJson(output, 400, "Bad Request", TermuxCliCore.error("bad Content-Length"))
                return
            }
            if (contentLength > TermuxCliCore.MAX_BODY) {
                sendJson(output, 413, "Payload Too Large", TermuxCliCore.error("request body too large"))
                return
            }
            if (headers["expect"]?.lowercase(Locale.ROOT)?.contains("100-continue") == true) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                output.flush()
            }
            val bodyBytes = ByteArray(contentLength.toInt())
            if (!readFully(input, bodyBytes)) {
                sendJson(output, 400, "Bad Request", TermuxCliCore.error("incomplete request body"))
                return
            }

            val request = try {
                TermuxCliCore.parseCommand(String(bodyBytes, Charsets.UTF_8))
            } catch (e: CliError) {
                sendJson(output, 400, "Bad Request", TermuxCliCore.error(e.message ?: "bad request"))
                return
            }
            var outcome: CommandResult? = null
            val json = try {
                outcome = TermuxCliCommands.execute(appContext, request.cmd, request.args)
                TermuxCliCore.ok(outcome?.result)
            } catch (e: CliError) {
                TermuxCliCore.error(e.message ?: "error")
            } catch (e: Throwable) {
                Log.w(TAG, "command failed: ${request.cmd}", e)
                TermuxCliCore.error("command failed: ${e.message ?: e.javaClass.simpleName}")
            }
            sendJson(output, 200, "OK", json)
            after = outcome?.afterResponse
        } catch (e: IOException) {
            Log.w(TAG, "connection error: ${e.javaClass.simpleName}")
        } catch (e: Exception) {
            Log.w(TAG, "connection failed: ${e.javaClass.simpleName}")
        } finally {
            closeQuietly(socket)
            val action = after
            if (action != null) {
                try {
                    action()
                } catch (e: Exception) {
                    Log.w(TAG, "after-response action failed: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    /** Reads request line + headers until CRLFCRLF / LFLF; null when missing or larger than [MAX_HEAD]. */
    private fun readHead(input: InputStream): String? {
        val buffer = ByteArray(MAX_HEAD + 4)
        var count = 0
        while (count < buffer.size) {
            val value = input.read()
            if (value < 0) return null
            buffer[count++] = value.toByte()
            if (count >= 2 && buffer[count - 2] == '\n'.code.toByte() && buffer[count - 1] == '\n'.code.toByte()) {
                val end = if (count >= 4 && buffer[count - 4] == '\r'.code.toByte() && buffer[count - 3] == '\n'.code.toByte()) {
                    count - 4
                } else {
                    count - 2
                }
                return String(buffer, 0, end, Charsets.US_ASCII)
            }
        }
        return null
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = try { input.read(buffer, offset, buffer.size - offset) } catch (e: IOException) { -1 }
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun sendJson(output: OutputStream, code: Int, reason: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n" +
            "Cache-Control: no-store\r\n\r\n"
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun closeQuietly(socket: Socket) {
        try { socket.close() } catch (ignored: Exception) {}
    }

    companion object {
        private const val TAG = "TermuxCli"
        private const val HOST = "127.0.0.1"
        private const val MAX_HEAD = 16 * 1024
        private const val REQUEST_TIMEOUT_MS = 10_000
    }
}
