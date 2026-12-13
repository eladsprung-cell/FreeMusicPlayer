package com.freemusicplayer.app

import com.freemusicplayer.app.data.remote.parseDurationMs
import com.freemusicplayer.app.data.remote.sha1
import com.freemusicplayer.app.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogicTest {
    @Test fun versionCodes() {
        assertEquals(10000L, Updater.codeFor("v1.0.0"))
        assertEquals(10203L, Updater.codeFor("1.2.3"))
        assertEquals(20100L, Updater.codeFor("v2.1"))
        assertEquals(10203L, Updater.codeFor("v1.2.3-beta"))
        assertNull(Updater.codeFor("latest"))
        assertNull(Updater.codeFor("v1.2.3.4"))
    }

    @Test fun durations() {
        assertEquals(225_000L, parseDurationMs("3:45"))
        assertEquals(3_723_000L, parseDurationMs("1:02:03"))
        assertEquals(225_400L, parseDurationMs("225.4"))
        assertEquals(0L, parseDurationMs("abc"))
        assertEquals(0L, parseDurationMs(null))
    }

    @Test fun podcastIndexAuthHash() {
        // sha1 of a known string (matches `echo -n abc | sha1sum`)
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", sha1("abc"))
    }
}
