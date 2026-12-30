package dev.octave.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryRevisionsTest {
    @Test
    fun olderRevisionAfterNewerUnreadRevisionDoesNotRewindTold() {
        val revisions = DeliveryRevisions()
        revisions.told("p1", 5)

        revisions.told("p1", 3)

        assertTrue(revisions.unread("p1"))
        revisions.read(4)
        assertTrue(revisions.unread("p1"))
        revisions.read(5)
        assertFalse(revisions.unread("p1"))
    }

    @Test
    fun olderRevisionAfterNewerReadRevisionDoesNotRewindTold() {
        val revisions = DeliveryRevisions()
        revisions.told("p1", 5)
        revisions.read(5)

        revisions.told("p1", 3)

        assertFalse(revisions.unread("p1"))
        revisions.told("p1", 6)
        assertTrue(revisions.unread("p1"))
    }

    @Test
    fun newPlaybackIdResetsBothToldAndRead() {
        val revisions = DeliveryRevisions()
        revisions.told("p1", 5)
        revisions.read(5)

        revisions.told("p2", 1)

        assertFalse(revisions.unread("p1"))
        assertTrue(revisions.unread("p2"))
        revisions.read(1)
        assertFalse(revisions.unread("p2"))
    }

    @Test
    fun olderReadDoesNotRewindRead() {
        val revisions = DeliveryRevisions()
        revisions.told("p1", 4)
        revisions.read(4)

        revisions.read(2)

        assertFalse(revisions.unread("p1"))
    }
}
