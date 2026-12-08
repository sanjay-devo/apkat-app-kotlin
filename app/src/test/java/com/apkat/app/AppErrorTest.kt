package com.apkat.app

import com.apkat.app.utils.AppError
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Error classification used by every timeout, offline and retry path (v1.0.3). */
class AppErrorTest {

    private fun timeoutCancellation(): TimeoutCancellationException = runBlocking {
        try {
            withTimeout(1) { delay(1_000) }
            error("withTimeout did not time out")
        } catch (e: TimeoutCancellationException) {
            e
        }
    }

    @Test
    fun timeoutCancellationIsTimeout() {
        assertTrue(AppError.from(timeoutCancellation()) is AppError.Timeout)
    }

    @Test
    fun wrappedCausesAreClassified() {
        assertTrue(AppError.from(RuntimeException("task failed", SocketTimeoutException("read"))) is AppError.Timeout)
        assertTrue(AppError.from(IllegalStateException("x", UnknownHostException("host"))) is AppError.Offline)
        assertTrue(AppError.from(RuntimeException("Permission denied")) is AppError.PermissionDenied)
        assertTrue(AppError.from(RuntimeException("Client is offline")) is AppError.Offline)
    }

    @Test
    fun appErrorPassesThroughAndUnknownFallsBack() {
        val e = AppError.Invalid("This request has expired.")
        assertSame(e, AppError.from(e))
        assertTrue(AppError.from(IllegalArgumentException("boom")) is AppError.Unknown)
    }
}
