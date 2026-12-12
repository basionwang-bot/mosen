/*
 * Local ADB TLS 1.3 & legacy RSA connection client for executing shell commands on-device.
 * Adapted from wangzan101/Mika (Apache-2.0).
 */
package com.mosen.phone.shell.adb

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import kotlin.concurrent.thread

internal class AdbConnectionException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    enum class Reason {
        NOT_LOCAL,
        CONNECT_FAILED,
        TLS_FAILED,
        UNAUTHORIZED,
        PROTOCOL,
    }
}

internal class AdbConnection private constructor(
    private val socket: Socket,
    private val input: DataInputStream,
    private val output: OutputStream,
    val banner: String,
    private val peerVersion: Int,
    private val peerMaxData: Int,
    private val timeoutMs: Int,
) : Closeable {
    private val streams = ConcurrentHashMap<Int, AdbStream>()
    private val nextId = AtomicInteger(1)
    @Volatile private var closed = false

    @Suppress("unused")
    private val reader = thread(isDaemon = true, name = "mosen-adb-reader") { readLoop() }

    val isClosed: Boolean get() = closed

    fun exec(command: String): AdbStream = open("exec:$command")

    fun open(destination: String): AdbStream {
        if (closed) throw IOException("adb connection closed")
        val s = AdbStream(nextId.getAndIncrement())
        streams[s.localId] = s
        send(AdbMessage(AdbMessage.OPEN, s.localId, 0, (destination + "\u0000").toByteArray(Charsets.UTF_8)))
        val ok = try {
            s.opened.get(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            streams.remove(s.localId)
            throw IOException("open '$destination' timed out", e)
        }
        if (!ok) {
            streams.remove(s.localId)
            throw IOException("device refused '$destination'")
        }
        return s
    }

    override fun close() {
        closed = true
        runCatching { socket.close() }
        streams.values.forEach { it.remoteClosed() }
        streams.clear()
    }

    private fun send(m: AdbMessage) {
        val bytes = m.encode()
        synchronized(output) {
            output.write(bytes)
            output.flush()
        }
    }

    private fun readLoop() {
        try {
            while (!closed) {
                val m = AdbMessage.read(
                    input,
                    AdbMessage.MAX_PAYLOAD,
                    peerVersion < AdbMessage.VERSION_SKIP_CHECKSUM,
                ) ?: break
                val s = streams[m.arg1]
                when (m.command) {
                    AdbMessage.OKAY -> if (s != null) {
                        if (s.remoteId == 0) {
                            s.remoteId = m.arg0
                            s.opened.complete(true)
                        } else {
                            s.acks.release()
                        }
                    }
                    AdbMessage.WRTE -> if (s != null) {
                        s.incoming.put(m.data)
                        send(AdbMessage(AdbMessage.OKAY, s.localId, s.remoteId))
                    }
                    AdbMessage.CLSE -> if (s != null) {
                        streams.remove(s.localId)
                        s.opened.complete(false)
                        s.remoteClosed()
                    }
                }
            }
        } catch (_: IOException) {
            // closed
        } finally {
            close()
        }
    }

    inner class AdbStream internal constructor(val localId: Int) : Closeable {
        @Volatile internal var remoteId = 0
        internal val opened = CompletableFuture<Boolean>()
        internal val acks = Semaphore(0)
        internal val incoming = LinkedBlockingQueue<ByteArray>()
        @Volatile private var remoteGone = false
        @Volatile private var localClosed = false

        fun read(): ByteArray? {
            val b = incoming.take()
            if (b === EOF) {
                incoming.put(EOF)
                return null
            }
            return b
        }

        fun readAll(): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) out.write(read() ?: return out.toByteArray())
        }

        fun readText(): String = readAll().toString(Charsets.UTF_8)

        fun write(data: ByteArray) {
            var pos = 0
            while (pos < data.size) {
                if (remoteGone || localClosed) throw IOException("stream closed")
                val n = minOf(peerMaxData, data.size - pos)
                send(AdbMessage(AdbMessage.WRTE, localId, remoteId, data.copyOfRange(pos, pos + n)))
                if (!acks.tryAcquire(timeoutMs.toLong(), TimeUnit.MILLISECONDS)) {
                    throw IOException("write not acknowledged")
                }
                if (remoteGone) throw IOException("stream closed")
                pos += n
            }
        }

        internal fun remoteClosed() {
            remoteGone = true
            opened.complete(false)
            acks.release()
            incoming.put(EOF)
        }

        override fun close() {
            if (localClosed) return
            localClosed = true
            if (!remoteGone && !closed) {
                runCatching { send(AdbMessage(AdbMessage.CLSE, localId, remoteId)) }
            }
            streams.remove(localId)
            remoteClosed()
        }
    }

    companion object {
        private val EOF = ByteArray(0)
        private val HOST_BANNER = "host::\u0000".toByteArray(Charsets.US_ASCII)

        fun open(
            host: String,
            port: Int,
            tls: AdbTls,
            timeoutMs: Int = 10_000,
            offerKey: Boolean = false,
            authWaitMs: Int = 60_000,
        ): AdbConnection {
            val target = AdbHosts.ownSocketAddress(host, port) ?: throw AdbConnectionException(
                AdbConnectionException.Reason.NOT_LOCAL,
                "refusing to connect to $host: adb is only reachable on this device",
            )
            val plain = Socket()
            try {
                plain.tcpNoDelay = true
                plain.connect(target, timeoutMs)
                plain.soTimeout = timeoutMs
            } catch (e: IOException) {
                runCatching { plain.close() }
                throw AdbConnectionException(
                    AdbConnectionException.Reason.CONNECT_FAILED,
                    "cannot connect to $host:$port",
                    e,
                )
            }
            try {
                return handshake(plain, target, tls, timeoutMs, offerKey, authWaitMs)
            } catch (e: Throwable) {
                runCatching { plain.close() }
                throw e
            }
        }

        private fun handshake(
            plain: Socket,
            target: InetSocketAddress,
            tls: AdbTls,
            timeoutMs: Int,
            offerKey: Boolean,
            authWaitMs: Int,
        ): AdbConnection {
            val out = plain.getOutputStream()
            out.write(AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, AdbMessage.MAX_PAYLOAD, HOST_BANNER).encode())
            out.flush()
            val first = AdbMessage.read(DataInputStream(plain.getInputStream()))
                ?: throw AdbConnectionException(AdbConnectionException.Reason.PROTOCOL, "device closed connection")
            return when (first.command) {
                AdbMessage.CNXN -> finish(plain, DataInputStream(plain.getInputStream()), out, first, timeoutMs)
                AdbMessage.STLS -> {
                    out.write(AdbMessage(AdbMessage.STLS, AdbMessage.STLS_VERSION, 0).encode())
                    out.flush()
                    val ssl = try {
                        tls.wrap(plain, target, client = true)
                    } catch (e: IOException) {
                        throw AdbConnectionException(AdbConnectionException.Reason.TLS_FAILED, "TLS handshake failed", e)
                    }
                    val input = DataInputStream(ssl.inputStream)
                    val cnxn = try {
                        AdbMessage.read(input)
                    } catch (e: SSLException) {
                        throw AdbConnectionException(
                            AdbConnectionException.Reason.UNAUTHORIZED,
                            "TLS rejected certificate (not paired?)",
                            e,
                        )
                    } catch (e: IOException) {
                        if (e is java.net.SocketTimeoutException) {
                            throw AdbConnectionException(AdbConnectionException.Reason.PROTOCOL, "no CNXN from device", e)
                        }
                        null
                    } ?: throw AdbConnectionException(
                        AdbConnectionException.Reason.UNAUTHORIZED,
                        "device closed connection after TLS (not paired?)",
                    )
                    if (cnxn.command != AdbMessage.CNXN) {
                        throw AdbConnectionException(AdbConnectionException.Reason.PROTOCOL, "expected CNXN, got $cnxn")
                    }
                    finish(ssl, input, ssl.outputStream, cnxn, timeoutMs)
                }
                AdbMessage.AUTH -> legacyAuth(plain, out, first, tls.identity, timeoutMs, offerKey, authWaitMs)
                else -> throw AdbConnectionException(AdbConnectionException.Reason.PROTOCOL, "unexpected $first")
            }
        }

        private fun legacyAuth(
            plain: Socket,
            out: OutputStream,
            first: AdbMessage,
            identity: AdbIdentity,
            timeoutMs: Int,
            offerKey: Boolean,
            authWaitMs: Int,
        ): AdbConnection {
            val input = DataInputStream(plain.getInputStream())
            var msg = first
            var signed = false
            while (true) {
                when {
                    msg.command == AdbMessage.CNXN -> return finish(plain, input, out, msg, timeoutMs)
                    msg.command == AdbMessage.AUTH && msg.arg0 == AdbMessage.AUTH_TOKEN && !signed -> {
                        out.write(
                            AdbMessage(
                                AdbMessage.AUTH,
                                AdbMessage.AUTH_SIGNATURE,
                                0,
                                LegacyAuth.sign(identity, msg.data),
                            ).encode(),
                        )
                        out.flush()
                        signed = true
                    }
                    msg.command == AdbMessage.AUTH && msg.arg0 == AdbMessage.AUTH_TOKEN -> {
                        if (!offerKey) {
                            throw AdbConnectionException(
                                AdbConnectionException.Reason.UNAUTHORIZED,
                                "key not authorized on adb tcp port",
                            )
                        }
                        val key = (identity.adbPublicKey + "\u0000").toByteArray(Charsets.US_ASCII)
                        out.write(AdbMessage(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY, 0, key).encode())
                        out.flush()
                        plain.soTimeout = authWaitMs
                    }
                    else -> throw AdbConnectionException(
                        AdbConnectionException.Reason.PROTOCOL,
                        "unexpected $msg during legacy auth",
                    )
                }
                msg = try {
                    AdbMessage.read(input)
                } catch (e: java.net.SocketTimeoutException) {
                    throw AdbConnectionException(AdbConnectionException.Reason.UNAUTHORIZED, "auth timed out", e)
                } catch (_: IOException) {
                    null
                } ?: throw AdbConnectionException(AdbConnectionException.Reason.UNAUTHORIZED, "connection closed during auth")
            }
        }

        private fun finish(
            socket: Socket,
            input: DataInputStream,
            out: OutputStream,
            cnxn: AdbMessage,
            timeoutMs: Int,
        ): AdbConnection {
            socket.soTimeout = 0
            val banner = cnxn.data.toString(Charsets.UTF_8).trimEnd('\u0000')
            val maxData = if (cnxn.arg1 in 1..AdbMessage.MAX_PAYLOAD) cnxn.arg1 else 4096
            return AdbConnection(socket, input, out, banner, cnxn.arg0, maxData, timeoutMs)
        }
    }
}
