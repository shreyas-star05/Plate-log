package com.microfoods.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.microfoods.core.Gemini
import com.microfoods.core.JMap
import com.microfoods.core.Json
import com.microfoods.core.Settings
import com.microfoods.core.bool
import com.microfoods.core.str
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps your Gemini key encrypted with a key that lives in the phone's secure hardware (Android Keystore).
 * The encrypted text is saved with your other data; it cannot be decrypted on another phone.
 */
object KeyVault {
    private const val ALIAS = "microfoods_gemini"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    /** Null if it cannot be read (e.g. data restored onto a new phone): the app then asks for the key again. */
    fun decrypt(enc: String): String? = runCatching {
        val all = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
    }.getOrNull()
}

private fun httpPost(url: String, body: String, headers: Map<String, String>, readTimeoutMs: Int): Pair<Int, String> {
    val c = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"; doOutput = true; instanceFollowRedirects = false
        connectTimeout = 15_000; readTimeout = readTimeoutMs
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
    }
    try {
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        if (code in 300..399) return code to (c.getHeaderField("Location") ?: "")
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        return code to text
    } finally {
        c.disconnect()
    }
}

private fun httpGet(url: String, readTimeoutMs: Int): Pair<Int, String> {
    val c = (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = readTimeoutMs
    }
    try {
        val code = c.responseCode
        if (code in 300..399) return code to (c.getHeaderField("Location") ?: "")
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        return code to text
    } finally {
        c.disconnect()
    }
}

/** Talks to Gemini directly with your key. Tries the next model when one is out of free quota or unavailable. */
object GeminiClient {
    /** Where Gemini lives. The emulator test points this at a local stand-in. */
    @Volatile var base: String = Gemini.BASE
    const val DEMO_KEY = "demo"

    class Answer(val text: String, val model: String)
    class Failure(val error: Gemini.ApiError) : Exception(error.friendly())

    fun generate(key: String, preferred: String, prompt: String, imageB64: String?, schema: Map<String, Any?>?, demo: () -> String): Answer {
        if (key == DEMO_KEY) {
            Thread.sleep(400)
            return Answer(demo(), "demo")
        }
        var last: Gemini.ApiError? = null
        for (model in Gemini.modelsToTry(preferred)) {
            var thinking = true
            var sch = schema
            while (true) {
                val body = Json.write(Gemini.request(model, prompt, imageB64, "image/jpeg", sch, thinking))
                val (code, text) = try {
                    httpPost(base + model + ":generateContent", body, mapOf("x-goog-api-key" to key), 90_000)
                } catch (e: SocketTimeoutException) {
                    throw Failure(Gemini.ApiError(-2, "TIMEOUT", e.message ?: "timeout"))
                } catch (e: IOException) {
                    throw Failure(Gemini.ApiError(-1, "OFFLINE", e.message ?: "no connection"))
                }
                val r = Gemini.parseReply(code, text)
                r.text?.let { return Answer(it, model) }
                val e = r.error!!
                last = e
                if (e.thinkingProblem && thinking) { thinking = false; continue }
                if (e.schemaProblem && sch != null) { sch = null; continue }
                break
            }
            if (last?.tryNextModel != true) throw Failure(last!!)
        }
        throw Failure(last ?: Gemini.ApiError(0, "", "No Gemini model answered."))
    }
}

/** Talks to your Apps Script. Endpoint "demo" answers with sample data so the app can be tried without a Sheet. */
class Backend(private val s: Settings) {
    fun call(body: Map<String, Any?>): String {
        if (s.demo) return Demo.sheet(body)
        if (!ready(s)) throw IOException("Add your Sheet link and token in Settings first.")
        val payload = Json.write(body + ("token" to s.token))
        // Google's script servers now and then sit on a request for a minute or more. Every action is safe to
        // repeat (rows carry their own ids), so a slow answer is tried once more before giving up.
        var (code, text) = withRetry { httpPost(s.endpoint, payload, emptyMap(), 45_000) }
        var hops = 0
        // Apps Script answers a POST with a redirect to the result, which must be fetched with GET
        while (code in 300..399 && hops < 5 && text.isNotEmpty()) {
            val url = text
            val r = withRetry { httpGet(url, 45_000) }
            code = r.first; text = r.second
            hops++
        }
        if (code == 404) throw IOException("The Sheet link was not found. Copy the web app link again (it ends in /exec).")
        if (code !in 200..299) throw IOException("The Sheet answered with error $code. Try again in a minute.")
        if (!text.trimStart().startsWith("{")) throw IOException("The Sheet link did not answer with data. In Apps Script: Deploy > Manage deployments, 'Who has access' must be 'Anyone'.")
        return text
    }

    private fun <T> withRetry(call: () -> T): T {
        var last: IOException? = null
        repeat(2) {
            try {
                return call()
            } catch (e: SocketTimeoutException) {
                // could not even connect: trying again will not help
                if (e.message?.contains("connect", ignoreCase = true) == true) throw IOException("No internet connection, or Google could not be reached.", e)
                last = e
            } catch (e: IOException) {
                throw IOException("No internet connection, or Google could not be reached.", e)
            }
        }
        throw IOException("The Sheet took too long to answer (Google's script servers are sometimes slow). Your meals are safe on the phone and will be sent later.", last)
    }

    fun callObj(body: Map<String, Any?>): JMap {
        val m = Json.parseObj(call(body))
        if (m.bool("ok") == false) throw SheetError(m.str("error") ?: "The Sheet reported an error.")
        return m
    }

    class SheetError(msg: String) : IOException(msg)

    companion object {
        /** Lets the emulator test use a plain-http stand-in for the Sheet. Never set in the app itself. */
        @Volatile var allowHttp = false

        fun ready(s: Settings): Boolean = s.demo || s.connected ||
            (allowHttp && s.endpoint.startsWith("http://") && s.token.length >= 16)
    }
}
