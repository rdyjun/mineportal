package com.mineportal.shell

import com.mineportal.nativeproto.DevicePlay
import com.mineportal.nativeproto.resumeMessage
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionWebSocketMessage
import platform.Foundation.NSURLSessionWebSocketTask
import platform.UIKit.UIApplication

@OptIn(ExperimentalForeignApi::class)
class AccountChannel(private val play: DevicePlay, private val onChange: () -> Unit) {
    @Volatile private var task: NSURLSessionWebSocketTask? = null

    fun start(deviceToken: String?) {
        open()
        resumeMessage(deviceToken.orEmpty())?.let { send(it) }
    }

    fun openLogin() {
        val url = NSURL.URLWithString("https://mineportal.kr/") ?: return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }

    fun send(json: String) {
        val socket = task ?: return
        socket.sendMessage(NSURLSessionWebSocketMessage(json)) { _ -> }
    }

    private fun open() {
        val url = NSURL.URLWithString("wss://mineportal.kr/app-ws") ?: return
        val request = NSMutableURLRequest.requestWithURL(url)
        val session =
            NSURLSession.sessionWithConfiguration(NSURLSessionConfiguration.defaultSessionConfiguration())
        val socket = session.webSocketTaskWithRequest(request)
        task = socket
        socket.resume()
        listen(socket)
    }

    private fun listen(socket: NSURLSessionWebSocketTask) {
        socket.receiveMessageWithCompletionHandler { message, error ->
            val text = message?.string
            if (text != null) {
                dispatch_async(dispatch_get_main_queue()) {
                    play.applyBackend(text)
                    onChange()
                }
            }
            if (error == null && task === socket) {
                listen(socket)
            }
        }
    }
}
