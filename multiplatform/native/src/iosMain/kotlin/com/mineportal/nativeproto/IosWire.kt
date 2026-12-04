package com.mineportal.nativeproto

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.create
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue as setHeader
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.AF_UNSPEC
import platform.posix.SHUT_RDWR
import platform.posix.SOCK_STREAM
import platform.posix.addrinfo
import platform.posix.close
import platform.posix.connect
import platform.posix.freeaddrinfo
import platform.posix.getaddrinfo
import platform.posix.memset
import platform.posix.read
import platform.posix.shutdown
import platform.posix.socket
import platform.posix.write
import platform.zlib.Z_OK
import platform.zlib.compress
import platform.zlib.compressBound
import platform.zlib.uncompress

@OptIn(ExperimentalForeignApi::class)
fun iosRandom(count: Int): ByteArray {
    val out = ByteArray(count)
    val status =
        out.usePinned { pinned ->
            SecRandomCopyBytes(kSecRandomDefault, count.convert(), pinned.addressOf(0))
        }
    if (status != 0) {
        throw ProtocolException("난수를 만들지 못했어요")
    }
    return out
}

@OptIn(ExperimentalForeignApi::class)
object IosCompression : Compression {
    override fun compress(raw: ByteArray): ByteArray =
        memScoped {
            val bound = compressBound(raw.size.convert()).toInt()
            val dest = ByteArray(bound)
            val written = alloc<ULongVar>()
            written.value = bound.toULong()
            val code =
                raw.usePinned { source ->
                    dest.usePinned { target ->
                        compress(
                            target.addressOf(0).reinterpret(),
                            written.ptr,
                            source.addressOf(0).reinterpret(),
                            raw.size.convert(),
                        )
                    }
                }
            if (code != Z_OK) {
                throw ProtocolException("압축하지 못했어요")
            }
            dest.copyOf(written.value.toInt())
        }

    override fun decompress(data: ByteArray, size: Int): ByteArray =
        memScoped {
            val dest = ByteArray(size)
            val written = alloc<ULongVar>()
            written.value = size.toULong()
            val code =
                data.usePinned { source ->
                    dest.usePinned { target ->
                        uncompress(
                            target.addressOf(0).reinterpret(),
                            written.ptr,
                            source.addressOf(0).reinterpret(),
                            data.size.convert(),
                        )
                    }
                }
            if (code != Z_OK || written.value.toInt() != size) {
                throw ProtocolException("압축이 맞지 않아요")
            }
            dest
        }
}

/** Opens a TCP socket on this phone. The API host is refused before DNS. */
@OptIn(ExperimentalForeignApi::class)
fun openTcp(host: String, port: Int, apiHost: String = "mineportal.kr"): Link {
    if (host.equals(apiHost, ignoreCase = true)) {
        throw ProtocolException("게임 접속은 이 기기에서 바로 열어야 해요")
    }
    val fd =
        memScoped {
            val hints = alloc<addrinfo>()
            memset(hints.ptr, 0, sizeOf<addrinfo>().convert())
            hints.ai_family = AF_UNSPEC
            hints.ai_socktype = SOCK_STREAM
            val resolved = alloc<kotlinx.cinterop.CPointerVar<addrinfo>>()
            if (getaddrinfo(host, port.toString(), hints.ptr, resolved.ptr) != 0) {
                throw ProtocolException("서버 주소를 찾지 못했어요")
            }
            var info = resolved.value
            var opened = -1
            while (info != null) {
                val candidate = socket(info.pointed.ai_family, info.pointed.ai_socktype, info.pointed.ai_protocol)
                if (candidate >= 0 && connect(candidate, info.pointed.ai_addr, info.pointed.ai_addrlen) == 0) {
                    opened = candidate
                    break
                }
                if (candidate >= 0) {
                    close(candidate)
                }
                info = info.pointed.ai_next
            }
            freeaddrinfo(resolved.value)
            if (opened < 0) {
                throw ProtocolException("서버에 연결하지 못했어요")
            }
            opened
        }
    return PosixLink(fd)
}

@OptIn(ExperimentalForeignApi::class)
private class PosixLink(private val fd: Int) : Link {
    private var closed = false
    override fun write(bytes: ByteArray) {
        bytes.usePinned { pinned ->
            var sent = 0
            while (sent < bytes.size) {
                val count = write(fd, pinned.addressOf(sent), (bytes.size - sent).convert()).toInt()
                if (count <= 0) {
                    throw ProtocolException("연결이 끊겼어요")
                }
                sent += count
            }
        }
    }

    override fun readExact(count: Int): ByteArray {
        val out = ByteArray(count)
        out.usePinned { pinned ->
            var got = 0
            while (got < count) {
                val n = read(fd, pinned.addressOf(got), (count - got).convert()).toInt()
                if (n <= 0) {
                    throw ProtocolException("연결이 끊겼어요")
                }
                got += n
            }
        }
        return out
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        shutdown(fd, SHUT_RDWR)
        platform.posix.close(fd)
    }
}

@OptIn(ExperimentalForeignApi::class)
fun iosHttp(method: String, url: String, body: String?): String {
    val nsUrl = NSURL.URLWithString(url) ?: throw ProtocolException("주소가 아니에요")
    val request = NSMutableURLRequest.requestWithURL(nsUrl)
    request.setHTTPMethod(method)
    if (body != null) {
        request.setHeader("application/json", forHTTPHeaderField = "Content-Type")
        val bytes = body.encodeToByteArray()
        bytes.usePinned { pinned ->
            request.setHTTPBody(
                NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong()),
            )
        }
    }
    val session =
        NSURLSession.sessionWithConfiguration(
            NSURLSessionConfiguration.defaultSessionConfiguration(),
        )
    var text = ""
    var failed: String? = null
    val gate = dispatch_semaphore_create(0)
    val task =
        session.dataTaskWithRequest(request) { data: NSData?, response: NSURLResponse?, error: NSError? ->
            if (error != null) {
                failed = error.localizedDescription
            } else {
                val http = response as? NSHTTPURLResponse
                text = data?.toKotlinString().orEmpty()
                if (http == null || http.statusCode.toLong() !in 200L..299L) {
                    failed = text.ifBlank { "목록을 주고받지 못했어요" }
                }
            }
            dispatch_semaphore_signal(gate)
        }
    task.resume()
    dispatch_semaphore_wait(gate, DISPATCH_TIME_FOREVER)
    session.finishTasksAndInvalidate()
    failed?.let { throw ProtocolException(it) }
    return text
}

@OptIn(ExperimentalForeignApi::class)
private fun platform.Foundation.NSData.toKotlinString(): String {
    val size = length.toInt()
    if (size == 0) {
        return ""
    }
    val out = ByteArray(size)
    out.usePinned { pinned ->
        platform.posix.memcpy(pinned.addressOf(0), bytes, length)
    }
    return out.decodeToString()
}
