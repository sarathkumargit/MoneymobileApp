package com.moneymobile.installment.security

import android.content.Context
import okhttp3.Interceptor
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer

/**
 * Signs every check-in (POST devices/heartbeat) with the hardware device key:
 *   X-MM-Ts  = trusted timestamp (always increasing)
 *   X-MM-Sig = ECDSA-SHA256( "<ts>." + exact request body ), base64 DER
 * If the phone has no registered key yet, nothing is added. If the chip refuses to sign this time, the body's
 * key_state is switched to "error" so the shop isn't alarmed by a one-off hiccup. Never blocks the request.
 */
class CheckinSigner(private val context: () -> Context?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val body = req.body
        val ctx = context()
        if (ctx == null || body == null || req.method != "POST" || !req.url.encodedPath.endsWith("/devices/heartbeat")) {
            return chain.proceed(req)
        }
        return try {
            if (DeviceKey.state(ctx) != "ok") return chain.proceed(req)
            val buf = Buffer()
            body.writeTo(buf)
            val bytes = buf.readByteArray()
            val ts = DeviceKey.nextTimestamp(ctx).toString()
            val sig = DeviceKey.sign(ts.toByteArray(Charsets.UTF_8) + ".".toByteArray(Charsets.UTF_8) + bytes)
            if (sig == null) {
                val text = String(bytes, Charsets.UTF_8).replace("\"key_state\":\"ok\"", "\"key_state\":\"error\"")
                chain.proceed(req.newBuilder().method(req.method, text.toByteArray(Charsets.UTF_8).toRequestBody(body.contentType())).build())
            } else {
                chain.proceed(
                    req.newBuilder()
                        .header("X-MM-Ts", ts)
                        .header("X-MM-Sig", sig)
                        .method(req.method, bytes.toRequestBody(body.contentType()))
                        .build()
                )
            }
        } catch (e: java.io.IOException) {
            throw e
        } catch (e: Exception) {
            chain.proceed(req)
        }
    }
}
