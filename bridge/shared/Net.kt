package pl.mati.emu

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.net.UnknownHostException
import java.security.cert.Certificate
import java.util.Collections
import java.util.WeakHashMap
import javax.net.ssl.HttpsURLConnection

/** „Brak internetu” tylko dla tej aplikacji: połączenia HTTP kończą się tak, jak bez sieci. */
object Net {
    @Volatile private var off = false
    private val live = Collections.synchronizedMap(WeakHashMap<HttpURLConnection, Boolean>())

    fun install() {
        val bases = mapOf("http" to URL("http://localhost/"), "https" to URL("https://localhost/"))
        try {
            URL.setURLStreamHandlerFactory { p -> bases[p]?.let { Handler(it) } }
        } catch (_: Error) {
        }
    }

    fun setOff(v: Boolean) {
        if (off == v) return
        off = v
        try { org.maplibre.android.MapLibre.setConnected(if (v) false else null) } catch (_: Throwable) {}
        if (v) {
            val open = synchronized(live) { live.keys.toList() }
            Thread { open.forEach { try { it.disconnect() } catch (_: Exception) {} } }.start()
        }
    }

    private class Handler(private val base: URL) : URLStreamHandler() {
        override fun getDefaultPort() = base.defaultPort
        override fun openConnection(u: URL): URLConnection = open(u, null)
        override fun openConnection(u: URL, p: Proxy?): URLConnection = open(u, p)
        private fun open(u: URL, p: Proxy?): URLConnection {
            if (off) return Dead(u)
            // adres zbudowany na „base” używa oryginalnej obsługi HTTP z Androida
            val real = URL(base, u.toExternalForm())
            val c = if (p != null) real.openConnection(p) else real.openConnection()
            if (c is HttpURLConnection) live[c] = true
            return c
        }
    }

    private class Dead(u: URL) : HttpsURLConnection(u) {
        private fun no(): Nothing = throw UnknownHostException("Unable to resolve host \"${url.host}\": No address associated with hostname")
        override fun connect() = no()
        override fun getInputStream(): InputStream = no()
        override fun getOutputStream(): OutputStream = no()
        @Throws(IOException::class) override fun getResponseCode(): Int = no()
        override fun getErrorStream(): InputStream? = null
        override fun getHeaderField(name: String?): String? = null
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = ""
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }
}
