package dev.octave.session

import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException

/**
 * A client for one server that holds no credential: for media links and public pictures.
 * It reaches only that server's origin, follows no redirect (a 3xx is returned as the failure it is),
 * answers no challenge, uses no proxy, and stores no cookie or answer.
 *
 * The app's network security config must permit cleartext, because Android cannot express the home
 * network's ranges; [ServerAddress] and this client hold plain HTTP to this device and the home network.
 */
fun serverClient(server: ServerAddress): OkHttpClient = serverClient(server, Dns.SYSTEM)

internal fun serverClient(server: ServerAddress, resolver: Dns): OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false)
    .followSslRedirects(false)
    .authenticator(Authenticator.NONE)
    .proxyAuthenticator(Authenticator.NONE)
    .proxy(Proxy.NO_PROXY)
    .cookieJar(CookieJar.NO_COOKIES)
    .cache(null)
    .dns(if (server.url.isHttps) resolver else homeOnly(resolver))
    .addInterceptor(onlyOrigin(server.url))
    .build()

private fun onlyOrigin(server: HttpUrl) = Interceptor { chain ->
    val url = chain.request().url
    val sameOrigin = url.scheme == server.scheme && url.host == server.host && url.port == server.port
    if (!sameOrigin) throw IOException("Refused: not the server's origin")
    chain.proceed(chain.request())
}

// A home name can resolve anywhere, so plain HTTP dials only the addresses that are still at home.
private fun homeOnly(resolver: Dns) = Dns { hostname ->
    val onlyThisDevice = classOfHost(hostname) == HostClass.LOOPBACK
    val allowed = resolver.lookup(hostname).filter { address ->
        val found = classOfAddress(address)
        found == HostClass.LOOPBACK || (found == HostClass.PRIVATE_LAN && !onlyThisDevice)
    }
    allowed.ifEmpty { throw UnknownHostException("Refused: not on the home network") }
}
