package com.campus.wifilogin

import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier

/**
 * The portal is reached by IP address but presents the college's CA-issued certificate, so normal
 * hostname matching fails. Android still checks the certificate chain; here we require that the
 * certificate belongs to the college. A copycat hotspot cannot obtain one.
 */
object PortalTrust {
    private const val DOMAIN = "iiitkottayam.ac.in"
    private const val DNS_NAME = 2

    fun maySendPassword(url: URL) = url.protocol == "https"

    fun isCollegeName(name: String): Boolean =
        name.lowercase().let { it == DOMAIN || it.endsWith(".$DOMAIN") }

    val verifier = HostnameVerifier { _, session ->
        val certificate = session.peerCertificates.firstOrNull() as? X509Certificate
        certificate?.subjectAlternativeNames.orEmpty()
            .any { it[0] == DNS_NAME && isCollegeName(it[1] as String) }
    }
}
