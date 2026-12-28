package com.blood.browser

import android.net.Uri
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal object Core {
    init { System.loadLibrary("dock") }
    private external fun run(op: Int, data: ByteArray, arg: ByteArray, charset: ByteArray): ByteArray?
    external fun blocked(host: ByteArray): Boolean
    fun call(op: Int, data: String = "", arg: String = "") =
        run(op, data.toByteArray(), arg.toByteArray(), byteArrayOf())?.decodeToString().orEmpty()

    fun route(raw: String): String {
        val s = raw.trim()
        val bang = s.substringBefore(" ")
        val input = when {
            bang in listOf("!g","!gh","!yt") -> bang + " " + Uri.encode(s.substringAfter(" ", ""))
            s.contains("://") -> s
            s.contains(" ") || !s.contains('.') -> "?" + Uri.encode(s)
            else -> "https://$s"
        }
        return checked(call(1,input))
    }

    fun html(text:String,url:String):String = runCatching {
        JSONObject(requireNotNull(run(5,text.toByteArray(),url.toByteArray(),"UTF-8".toByteArray())).decodeToString()).getString("markdown")
    }.getOrDefault("")
    fun checked(url: String): String {
        val u = URI(url)
        require(u.scheme == "https" && u.host != null && u.userInfo == null && url.length <= 8192)
        return url
    }

    fun reader(start: String, burner: Boolean): JSONObject {
        var uri = URI(checked(start))
        repeat(7) {
            require(!blocked(uri.host.toByteArray()))
            val c = uri.toURL().openConnection() as HttpsURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 12000
                c.readTimeout = 15000
                c.useCaches = false
                if (c.responseCode in listOf(301,302,303,307,308)) {
                    uri = URI(checked(call(1,uri.resolve(c.getHeaderField("Location")).toString())))
                    return@repeat
                }
                require(c.responseCode == 200)
                val mime = c.contentType.orEmpty()
                require(mime.substringBefore(';').trim().lowercase() in listOf("text/html","application/xhtml+xml"))
                val charset = Regex("(?i)charset=([^; ]+)").find(mime)?.groupValues?.get(1)?.trim('"').orEmpty()
                val bytes = c.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        require(out.size()+n <= 2097152)
                        out.write(buf,0,n)
                    }
                    out.toByteArray()
                }
                val result = run(if (burner) 6 else 5,bytes,uri.toString().toByteArray(),charset.toByteArray())
                return JSONObject(requireNotNull(result).decodeToString())
            } finally { c.disconnect() }
        }
        error("Too many redirects")
    }
}
