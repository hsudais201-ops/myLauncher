package dev.mclauncher.auth

import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Runs [refresh], or keeps [saved] if the network cannot be reached, so single-player still works
 * without a connection. The second value says whether the saved one was kept. A server that
 * answers and refuses is still an error.
 */
inline fun <T> savedIfUnreachable(saved: T, refresh: () -> T): Pair<T, Boolean> = try {
    refresh() to false
} catch (e: IOException) {
    if (!isUnreachable(e)) throw e
    saved to true
}

fun isUnreachable(e: IOException): Boolean =
    e is UnknownHostException || e is SocketException || e is SocketTimeoutException
