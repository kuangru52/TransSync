package com.kuangru52.transsync

import okhttp3.Request
import okio.Timeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.IOException

class TorrentRepositoryRequestHandleTest {

    @Test
    fun cancelCancelsAlreadyAttachedCalls() {
        val handle = TorrentRepository.RequestHandle()
        val call = FakeCall()
        handle.attach(call)

        handle.cancel()

        assertTrue(call.cancelledFlag)
        assertTrue(handle.isCancelled())
    }

    @Test
    fun attachingAfterCancelCancelsCallImmediately() {
        val handle = TorrentRepository.RequestHandle()
        handle.cancel()
        val call = FakeCall()

        handle.attach(call)

        assertTrue(call.cancelledFlag)
    }

    @Test
    fun activeHandleDoesNotCancelCallPrematurely() {
        val handle = TorrentRepository.RequestHandle()
        val call = FakeCall()

        handle.attach(call)

        assertFalse(call.cancelledFlag)
        assertFalse(handle.isCancelled())
    }

    private class FakeCall : Call<Any> {
        @Volatile var cancelledFlag = false
            private set

        override fun request(): Request = Request.Builder().url("https://example.org/").build()
        override fun timeout(): Timeout = Timeout()
        override fun execute(): Response<Any> = throw IOException("Not used in this test")
        override fun enqueue(callback: Callback<Any>) = Unit
        override fun isExecuted(): Boolean = false
        override fun cancel() { cancelledFlag = true }
        override fun isCanceled(): Boolean = cancelledFlag
        override fun clone(): Call<Any> = FakeCall()
    }
}
