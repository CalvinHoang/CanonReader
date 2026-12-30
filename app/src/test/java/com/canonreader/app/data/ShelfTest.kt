package com.canonreader.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTest {
    private val two = Shelf().start("crito").start("apology")

    private fun Shelf.order() = open.map { it.workId to it.nextPart }

    @Test
    fun finishingAPartBringsTheOtherBookForward() {
        assertEquals(listOf("apology" to 0, "crito" to 0), two.order())
        val next = two.finished("apology", part = 0, parts = 8, now = 5)
        assertEquals(listOf("crito" to 0, "apology" to 1), next.order())
        assertEquals(5L, next.book("apology")?.lastReadAt)
    }

    @Test
    fun onlyTheWaitingPartMovesABookOn() {
        assertEquals(two, two.finished("apology", part = 3, parts = 8, now = 5))
        assertEquals(two, two.finished("meno", part = 0, parts = 8, now = 5))
    }

    @Test
    fun theLastPartTakesTheBookOffTheShelf() {
        val end = (0 until 4).fold(two) { shelf, part -> shelf.finished("crito", part, 4, now = 5) }
        assertNull(end.book("crito"))
        assertEquals(listOf("apology" to 0), end.order())
    }

    @Test
    fun aBookPutDownKeepsItsPlace() {
        val down = two.finished("apology", 0, 8, 5).putDown("apology")
        assertEquals(listOf("crito" to 0), down.order())
        assertEquals(listOf("apology" to 1, "crito" to 0), down.start("apology").order())
    }

    @Test
    fun holdsThreeBooks() {
        val full = two.start("meno")
        assertTrue(full.isFull)
        assertEquals(full, full.start("ion"))
        assertEquals(3, full.putDown("crito").start("ion").open.size)
    }

    @Test
    fun unmarkingAPartBringsItBack() {
        val read = two.finished("apology", 0, 8, 5)
        assertEquals(0, read.unfinished("apology", 0).book("apology")?.nextPart)
        assertEquals(read, read.unfinished("apology", 4))
    }
}
