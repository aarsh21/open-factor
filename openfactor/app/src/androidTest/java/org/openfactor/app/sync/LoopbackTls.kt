package org.openfactor.app

import android.os.Bundle
import android.util.Base64
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/** Per-instrumentation-process trust only. Does not change the device trust store or hostname checks. */
internal class LoopbackTls(args: Bundle) : java.io.Closeable {
    private val previous = HttpsURLConnection.getDefaultSSLSocketFactory()
    val server = "https://127.0.0.1:${args.getString("ofSyncPort")!!.toInt()}"

    init {
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(
            Base64.decode(args.getString("ofSyncCert"), Base64.DEFAULT).inputStream(),
        )
        val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("fixture", cert) }
        val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keys) }
        HttpsURLConnection.setDefaultSSLSocketFactory(SSLContext.getInstance("TLS").apply { init(null, managers.trustManagers, null) }.socketFactory)
    }

    override fun close() = HttpsURLConnection.setDefaultSSLSocketFactory(previous)
}
