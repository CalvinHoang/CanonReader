package com.canonreader.app.feed

import android.os.Process
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CanonFeedProviderAuthTest {

    @Test
    fun selfCallerIsAuthorized() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(FeedCallerAuth.isAuthorizedCaller(context, Process.myUid()))
    }

    @Test
    fun unknownUidIsRejected() {
        val context = RuntimeEnvironment.getApplication()
        val foreignUid = Process.myUid() + 9999
        assertFalse(FeedCallerAuth.isAuthorizedCaller(context, foreignUid))
    }

    @Test(expected = SecurityException::class)
    fun requireAuthorizedCallerThrowsForUnauthorizedUid() {
        val context = RuntimeEnvironment.getApplication()
        FeedCallerAuth.requireAuthorizedCaller(context, Process.myUid() + 9999)
    }
}
