package ai.havencore.companion

import ai.havencore.companion.pairing.*
import ai.havencore.companion.ui.today.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** The overlay's arithmetic and its drawing, on invented paths. Each picture is drawn into a
 * plain bitmap the size of a viewport and read back pixel by pixel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class EventOverlayTest {
    private val walker = EventSubjectColors[0]
    private val runner = EventSubjectColors[1]
    private val all = DefaultEventLayers or EventLayer.Still.bit

    private fun subject(id: String, label: String = "person", static: Boolean = false, ignored: Boolean = false) =
        EventSubject(id, label, static = static, ignored = ignored)

    private fun point(t: Int, left: Float, top: Float, right: Float, bottom: Float) = listOf(t.toFloat(), left, top, right, bottom)

    /** One walker in three pieces: seen, joined on after two seconds out of view, then lost for a moment. */
    private val walk = EventPath("s1", 0, false, 1000, 12000, null, listOf(
        EventPathPiece(null, listOf(point(1000, 0.10f, 0.20f, 0.20f, 0.60f), point(3000, 0.30f, 0.20f, 0.40f, 0.60f))),
        EventPathPiece("joined", listOf(point(5000, 0.50f, 0.20f, 0.60f, 0.60f), point(7000, 0.50f, 0.40f, 0.60f, 0.80f))),
        EventPathPiece("lapse", listOf(point(9000, 0.70f, 0.40f, 0.80f, 0.80f), point(12000, 0.80f, 0.40f, 0.90f, 0.80f))),
    ))
    private val car = EventPath("s2", 1, true, 0, 20000, listOf(0.05f, 0.70f, 0.15f, 0.90f))
    private val report = EventReport("20261220-101500-porch", "porch", has_video = true,
        subjects = listOf(subject("s1"), subject("s2", "vehicle", static = true)))

    private fun drawing(vararg paths: EventPath, zones: EventZones = EventZones(), state: String = "ready",
                        subjects: List<EventSubject> = report.subjects) =
        eventDrawing(EventOverlay(report.id, "porch", state, paths.toList(), zones), report.copy(subjects = subjects)) { "Probably $it" }

    private class Picture(val bitmap: Bitmap, val frame: Rect) {
        fun at(x: Float, y: Float) = bitmap.getPixel(x.toInt().coerceIn(0, bitmap.width - 1), y.toInt().coerceIn(0, bitmap.height - 1))
        fun share(x: Float, y: Float) = at(frame.left + x * frame.width, frame.top + y * frame.height)
        /** How much of [color] shows at a point of the picture, 0 to 255. The background is black. */
        fun ink(x: Float, y: Float, color: Int): Int {
            var best = 0
            for (dx in -2..2) for (dy in -2..2) {
                val pixel = at(frame.left + x * frame.width + dx, frame.top + y * frame.height + dy)
                val parts = listOf(Color.red(pixel) to Color.red(color), Color.green(pixel) to Color.green(color),
                    Color.blue(pixel) to Color.blue(color))
                // The same hue at some strength: every channel is the colour's share of one alpha.
                val strong = parts.maxOf { it.second }
                val alpha = parts.first { it.second == strong }.first * 255 / strong
                if (parts.all { abs(it.first - it.second * alpha / 255) <= 12 }) best = maxOf(best, alpha)
            }
            return best
        }
        /** Pixels that are not background along a horizontal run through a point. */
        fun across(x: Float, y: Float, reach: Int = 12): Int {
            val row = (frame.top + y * frame.height).toInt()
            val column = (frame.left + x * frame.width).toInt()
            return (column - reach..column + reach).count { Color.red(bitmap.getPixel(it, row)) + Color.green(bitmap.getPixel(it, row)) > 40 }
        }
    }

    private fun paint(
        drawing: EventDrawing, t: Long, zoom: EventZoom, layers: Int = all, highlight: String? = null, dp: Float = 2f,
    ): Picture {
        val bitmap = Bitmap.createBitmap(zoom.viewport.width, zoom.viewport.height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLACK)
        val frame = zoom.frame()
        EventPainter(dp, dp).draw(Canvas(bitmap), drawing, frame.left, frame.top, frame.width, frame.height,
            bitmap.width.toFloat(), t, layers, highlight)
        return Picture(bitmap, frame)
    }

    private fun view(width: Int, height: Int, ratio: Float) = EventZoom().apply { layout(IntSize(width, height), ratio) }

    @Test fun boxesAreInterpolatedBetweenPointsAndHeldBriefly() {
        val piece = drawing(walk).traces.single().pieces.first()
        val box = FloatArray(4)
        assertFalse(piece.boxAt(999, box))
        assertTrue(piece.boxAt(1000, box))
        assertArrayEquals(floatArrayOf(0.10f, 0.20f, 0.20f, 0.60f), box, 1e-4f)
        assertTrue(piece.boxAt(1500, box))
        assertArrayEquals(floatArrayOf(0.15f, 0.20f, 0.25f, 0.60f), box, 1e-4f)
        assertTrue(piece.boxAt(2999, box))
        assertEquals(0.30f, box[0], 1e-3f)
        // The last box stays for a moment, then the subject is out of view.
        assertTrue(piece.boxAt(3000 + EventBoxHoldMs, box))
        assertArrayEquals(floatArrayOf(0.30f, 0.20f, 0.40f, 0.60f), box, 1e-4f)
        assertFalse(piece.boxAt(3001 + EventBoxHoldMs, box))
        assertEquals(-1, piece.before(0))
        assertEquals(0, piece.before(2999))
        assertEquals(1, piece.before(Long.MAX_VALUE))
        // A long piece is searched, not walked.
        val long = EventPiece(false, LongArray(5000) { it * 200L }, FloatArray(20000) { (it / 4) / 5000f })
        assertEquals(2500, long.before(500_100))
        assertTrue(long.boxAt(500_100, box))
        assertEquals(0.5001f, box[0], 1e-4f)
    }

    @Test fun clipTimeMapsStraightOntoTheBoxesForBothPictureShapes() {
        val drawing = drawing(walk, car)
        // Each camera's picture inside the 16:9 view of a phone held upright, and full screen on its side.
        for ((ratio, width, height) in listOf(Triple(32f / 9, 780, 439), Triple(8f / 3, 780, 439),
            Triple(32f / 9, 1800, 810), Triple(8f / 3, 1800, 810))) {
            val zoom = view(width, height, ratio)
            val frame = zoom.frame()
            assertEquals(ratio, frame.width / frame.height, 0.01f)
            assertTrue(frame.left >= 0f && frame.top >= 0f)
            for ((t, left, top) in listOf(Triple(1000L, 0.10f, 0.20f), Triple(2000L, 0.20f, 0.20f), Triple(6000L, 0.50f, 0.30f),
                Triple(12000L, 0.80f, 0.40f))) {
                val picture = paint(drawing, t, zoom)
                // The left and bottom edges of the box, halfway along each.
                assertTrue("$ratio $t", picture.ink(left, top + 0.2f, walker) > 200)
                assertTrue("$ratio $t", picture.ink(left + 0.05f, top + 0.4f, walker) > 200)
                // Nothing of it is left where it was two seconds earlier or will be two seconds later.
                assertEquals(0, picture.ink(left - 0.07f, top + 0.2f, walker))
                assertEquals(0, picture.ink(left + 0.17f, top + 0.2f, walker))
            }
            // Out of view between the pieces: no box at all.
            for (t in listOf(500L, 4000L, 8000L, 12500L)) {
                val picture = paint(drawing, t, zoom, layers = EventLayer.Boxes.bit)
                assertTrue("$ratio $t", (0 until picture.bitmap.width step 3).none { x ->
                    (0 until picture.bitmap.height step 3).any { y -> picture.bitmap.getPixel(x, y) != Color.BLACK }
                })
            }
        }
    }

    @Test fun pathGrowsWithTheClipAndBridgesJoinedGapsWithDots() {
        val drawing = drawing(walk)
        val zoom = view(1600, 900, 16f / 9)
        val paths = EventLayer.Paths.bit
        // The path runs along the bottom centre of the boxes, only as far as the clip has played.
        var picture = paint(drawing, 2000, zoom, paths)
        assertTrue(picture.ink(0.20f, 0.60f, walker) > 100)
        assertTrue(picture.ink(0.24f, 0.60f, walker) > 100)
        assertEquals(0, picture.ink(0.30f, 0.60f, walker))
        assertEquals(0, picture.ink(0.45f, 0.60f, walker))
        // Before the subject appears there is no path.
        assertEquals(0, paint(drawing, 900, zoom, paths).ink(0.15f, 0.60f, walker))

        // After the join the first piece is whole and a dotted bridge crosses the gap.
        picture = paint(drawing, 5000, zoom, paths)
        val solid = (16..34).map { picture.ink(it / 100f, 0.60f, walker) }
        assertTrue(solid.all { it > 100 })
        val bridge = (37..53).map { step -> (0..3).maxOf { picture.ink(step / 100f + it / 400f, 0.60f, walker) } }
        val dots = (370..530).map { picture.share(it / 1000f, 0.60f) != Color.BLACK }
        assertTrue(dots.any { it } && dots.any { !it })
        assertTrue(dots.zipWithNext().count { it.first != it.second } >= 6)
        assertTrue(bridge.any { it > 100 })

        // A lapse of the same track is still its path: the line carries on unbroken.
        picture = paint(drawing, 9000, zoom, paths)
        val lapse = (56..74).map { picture.share(it / 100f, 0.80f) != Color.BLACK }
        assertTrue(lapse.all { it })
        assertTrue(picture.ink(0.55f, 0.70f, walker) > 100)
        // The whole path at the end, and none of it with the layer off.
        picture = paint(drawing, 20000, zoom, paths)
        assertTrue(picture.ink(0.80f, 0.80f, walker) > 100)
        assertEquals(0, paint(drawing, 20000, zoom, EventLayer.Boxes.bit).ink(0.25f, 0.60f, walker))
    }

    @Test fun overlayMovesWithPinchAndPanAndKeepsItsLineWidth() {
        val drawing = drawing(walk, car)
        val zoom = view(1600, 900, 32f / 9)
        val fitted = paint(drawing, 1000, zoom, EventLayer.Boxes.bit)
        assertEquals(450f, fitted.frame.height, 0.5f)
        val width = fitted.across(0.10f, 0.40f)
        assertTrue("$width", width in 3..6)

        // Two and a half times closer around the walker, as two fingers would.
        val fingers = Offset(fitted.frame.left + 0.15f * fitted.frame.width, 450f)
        zoom.transform(fingers, Offset.Zero, 2.5f)
        var close = paint(drawing, 1000, zoom, EventLayer.Boxes.bit)
        assertEquals(1125f, close.frame.height, 1f)
        assertTrue(close.ink(0.10f, 0.40f, walker) > 200)
        assertTrue(close.ink(0.20f, 0.40f, walker) > 200)
        assertTrue(close.ink(0.15f, 0.60f, walker) > 200)
        assertTrue(close.ink(0.15f, 0.20f, walker) > 200)
        // The box is two and a half times as large on screen and its line is as thin as before.
        assertEquals(2.5f * 0.10f * fitted.frame.width, 0.10f * close.frame.width, 1f)
        assertEquals(width, close.across(0.10f, 0.40f))
        // Its old place on screen is now the inside of the box, and empty.
        assertEquals(Color.BLACK, close.at(fitted.frame.left + 0.10f * fitted.frame.width, fitted.frame.top + 0.40f * fitted.frame.height))

        // Dragging moves box and picture by the same amount.
        val before = close.frame
        zoom.transform(Offset(800f, 450f), Offset(-30f, 60f), 1f)
        close = paint(drawing, 1000, zoom, EventLayer.Boxes.bit)
        assertEquals(before.left - 30f, close.frame.left, 0.5f)
        assertEquals(before.top + 60f, close.frame.top, 0.5f)
        assertTrue(close.ink(0.10f, 0.40f, walker) > 200)
        assertTrue(Picture(close.bitmap, before.translate(-30f, 60f)).ink(0.10f, 0.40f, walker) > 200)
        assertEquals(0, Picture(close.bitmap, before).ink(0.10f, 0.40f, walker))

        // Text keeps its size as well: the label is as tall zoomed as fitted.
        fun labelHeight(picture: Picture): Int {
            val x = (picture.frame.left + 0.10f * picture.frame.width + 6).toInt()
            val top = (picture.frame.top + 0.20f * picture.frame.height).toInt()
            return (top - 60 until top - 4).count { picture.bitmap.getPixel(x, it) == walker }
        }
        zoom.reset()
        val small = labelHeight(paint(drawing, 1000, zoom))
        zoom.transform(fingers, Offset.Zero, 2.5f)
        assertEquals(small.toFloat(), labelHeight(paint(drawing, 1000, zoom)).toFloat(), 1f)
        assertTrue("$small", small > 15)
    }

    @Test fun layersHighlightAndStillSubjects() {
        val drawing = drawing(walk, car, EventPath("s3", 2, false, 1000, 3000, null,
            listOf(EventPathPiece(null, listOf(point(1000, 0.60f, 0.10f, 0.70f, 0.30f), point(3000, 0.60f, 0.10f, 0.70f, 0.30f))))),
            subjects = report.subjects + subject("s3"))
        val zoom = view(1600, 900, 16f / 9)
        assertEquals(listOf(walker, EventStillColor, EventSubjectColors[2]), drawing.traces.map { it.color })
        assertEquals(EventLayer.entries.filter { it != EventLayer.Zones }, drawing.layers)

        // The parked car waits for its layer or for its card.
        var picture = paint(drawing, 2000, zoom, DefaultEventLayers)
        assertEquals(0, picture.ink(0.05f, 0.80f, EventStillColor))
        assertTrue(picture.ink(0.60f, 0.20f, EventSubjectColors[2]) > 200)
        picture = paint(drawing, 2000, zoom, all)
        assertTrue(picture.ink(0.05f, 0.75f, EventStillColor) > 150)
        picture = paint(drawing, 2000, zoom, DefaultEventLayers, highlight = "s2")
        assertTrue(picture.ink(0.05f, 0.75f, EventStillColor) > 150)
        // It is drawn only for the time it was seen.
        assertEquals(0, paint(drawing, 25000, zoom, all).ink(0.05f, 0.80f, EventStillColor))

        // A chosen subject is drawn heavier and the others fade.
        val plain = paint(drawing, 2000, zoom, DefaultEventLayers)
        val chosen = paint(drawing, 2000, zoom, DefaultEventLayers, highlight = "s3")
        assertTrue(chosen.across(0.60f, 0.20f) > plain.across(0.60f, 0.20f))
        assertTrue(plain.ink(0.20f, 0.40f, walker) > 200)
        assertTrue(chosen.ink(0.20f, 0.40f, walker) in 40..130)
        // A subject that is not in this event changes nothing.
        assertTrue(paint(drawing, 2000, zoom, DefaultEventLayers, highlight = "gone").ink(0.20f, 0.40f, walker) > 200)

        // Boxes off leaves the path. Everything off leaves the picture alone.
        picture = paint(drawing, 2000, zoom, EventLayer.Paths.bit)
        assertEquals(0, picture.ink(0.20f, 0.40f, walker))
        assertTrue(picture.ink(0.20f, 0.60f, walker) > 100)
        picture = paint(drawing, 2000, zoom, 0)
        assertTrue((0 until 1600 step 4).none { x -> (0 until 900 step 4).any { y -> picture.bitmap.getPixel(x, y) != Color.BLACK } })
    }

    @Test fun zonesAreFaintAndOnlyTheTaggedOnes() {
        val zones = EventZones("current", listOf(
            EventArea("Yard", "property", listOf(listOf(0.1f, 0.5f), listOf(0.9f, 0.5f), listOf(0.9f, 0.9f), listOf(0.1f, 0.9f))),
            EventArea("Road", "ignore", listOf(listOf(0f, 0f), listOf(1f, 0f), listOf(1f, 0.2f))),
            EventArea("Two corners", "door", listOf(listOf(0f, 0f), listOf(1f, 1f))),
            EventArea("Not a number", "door", listOf(listOf(0f, 0f), listOf(1f, Float.NaN), listOf(1f, 1f))),
        ), listOf(EventLine("Kerb", "left", listOf(listOf(0.2f, 0.3f), listOf(0.8f, 0.3f))),
            EventLine("Dot", "right", listOf(listOf(0.2f, 0.3f)))))
        val drawing = drawing(walk, zones = zones)
        assertEquals(listOf("Yard", "Road", "Kerb"), drawing.shapes.map { it.name })
        assertEquals(listOf(true, true, false), drawing.shapes.map { it.area })
        assertTrue(drawing.shapes[1].dashed && !drawing.shapes[0].dashed && !drawing.shapes[2].right)
        assertTrue(EventLayer.Zones in drawing.layers)
        val zoom = view(1600, 900, 16f / 9)
        val picture = paint(drawing, 0, zoom, EventLayer.Zones.bit)
        // An edge at half strength, a fill that barely tints and a line with a tick on its inside.
        assertTrue(picture.ink(0.5f, 0.5f, 0xFF63D76B.toInt()) in 90..170)
        val inside = picture.share(0.3f, 0.8f)
        assertTrue(inside != Color.BLACK && Color.green(inside) < 40)
        assertTrue(picture.ink(0.35f, 0.3f, 0xFFFFE14D.toInt()) in 110..200)
        assertTrue(picture.ink(0.5f, 0.3f - 6f / 900, 0xFFFFE14D.toInt()) > 60)
        assertEquals(0, picture.ink(0.5f, 0.3f + 12f / 900, 0xFFFFE14D.toInt()))
        assertEquals(Color.BLACK, paint(drawing, 0, zoom, EventLayer.Boxes.bit).share(0.3f, 0.8f))

        // Shapes that were redrawn since, or could not be read, are not drawn. Only a redraw is worth a note.
        for ((state, notes) in listOf("changed" to listOf(R.string.evt_zones_changed), "unavailable" to emptyList(),
            "none" to emptyList(), "later" to emptyList())) {
            val other = drawing(walk, zones = zones.copy(state = state))
            assertTrue(other.shapes.isEmpty() && EventLayer.Zones !in other.layers)
            assertEquals(notes, other.notes)
        }
    }

    @Test fun missingAndUnreadableDataIsLeftOut() {
        // Nothing to draw: the session keeps no drawing and the screen shows no chips.
        val none = drawing(state = "none")
        assertTrue(none.traces.isEmpty() && none.shapes.isEmpty() && none.notes.isEmpty() && none.layers.isEmpty())
        // Too much moved: the still boxes that were sent remain, with the reason.
        val large = drawing(car, state = "too_large")
        assertEquals(listOf(R.string.evt_draw_too_large), large.notes)
        assertEquals(listOf("s2"), large.traces.map { it.id })
        assertEquals(listOf(EventLayer.Boxes, EventLayer.Still), large.layers)

        val odd = drawing(
            // Not in the report, so there is no card to explain it.
            walk.copy(id = "s9"),
            // Points that are short, not numbers, out of order or before the clip are skipped.
            EventPath("s1", 0, false, 0, 0, null, listOf(
                EventPathPiece(null, listOf(listOf(1000f, 0.1f, 0.2f), point(2000, 0.3f, 0.9f, 0.1f, 0.2f),
                    point(2000, 0.5f, 0.5f, 0.6f, 0.6f), point(1500, 0.5f, 0.5f, 0.6f, 0.6f),
                    listOf(3000f, Float.NaN, 0f, 1f, 1f), point(-5, 0f, 0f, 1f, 1f), point(4000, -1f, 0.5f, 2f, 0.75f))),
                EventPathPiece("joined", emptyList()),
                EventPathPiece("joined", listOf(point(500, 0.2f, 0.2f, 0.4f, 0.4f))))),
            // A still subject without its box, and a moving one without a path.
            car.copy(box = listOf(0.1f, 0.2f)), EventPath("s3", 2), subjects = report.subjects + subject("s3"))
        val trace = odd.traces.single()
        assertEquals("s1", trace.id)
        // In time order, corners the right way round and inside the picture.
        assertEquals(listOf(500L, 2000L), trace.pieces.map { it.start })
        assertEquals(listOf(true, false), trace.pieces.map { it.joined })
        assertArrayEquals(longArrayOf(2000, 4000), trace.pieces[1].times)
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.3f, 0.9f, 0f, 0.5f, 1f, 0.75f), trace.pieces[1].boxes, 1e-6f)
        assertEquals(500L, trace.start)
        assertEquals(4000L, trace.end)
        // Drawing it does not fail at any time, and an empty viewport draws nothing.
        val zoom = view(800, 450, 32f / 9)
        for (t in listOf(0L, 500L, 1200L, 2000L, 3000L, 4000L, 9000L)) paint(odd, t, zoom)
        val flat = EventZoom()
        assertEquals(Rect.Zero, flat.frame())
        EventPainter(2f, 2f).draw(Canvas(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)), odd, 0f, 0f, 0f, 0f, 4f, 1000, all, null)

        // An ignored subject is quiet like a still one, and colours follow the report's order past the palette's end.
        val many = drawing(walk.copy(order = 9), walk.copy(id = "s3", order = -1),
            subjects = listOf(subject("s1"), subject("s3", ignored = true)))
        assertEquals(listOf(EventSubjectColors[1], EventStillColor), many.traces.map { it.color })
        assertEquals(listOf(false, true), many.traces.map { it.quiet })
        assertNotEquals(walker, runner)
    }

    @Test fun labelsSayWhatAndWhoWithoutAScore() {
        fun text(subject: EventSubject) = eventBoxLabel(subject) { "Probably $it" }
        assertEquals("Person · Taylor", text(EventSubject("s1", "person", name = "Taylor", confidence = 0.91)))
        assertEquals("Person · Probably Taylor",
            text(EventSubject("s1", "person", carried = EventCarried("Taylor", "20261220-101200-porch"))))
        assertEquals("Person", text(EventSubject("s1", "person", face_result = "unknown_person")))
        assertEquals("Car", text(EventSubject("s2", "vehicle", type = "car")))
        assertEquals("Pickup truck", text(EventSubject("s2", "vehicle", type = "pickup_truck")))
        // The settled species, not the detector's first guess.
        assertEquals("Cat", text(EventSubject("a1", "animal", type = "dog", species = EventSpecies("cat", "medium"))))
        assertEquals("Dog", text(EventSubject("a1", "animal", type = "dog", species = EventSpecies(null, null))))
        assertEquals("Object", text(EventSubject("x")))
        val named = drawing(walk, subjects = listOf(EventSubject("s1", "person", name = "Taylor", confidence = 0.91)))
        assertEquals("Person · Taylor", named.traces.single().label)
    }

    @Test fun aLongBusyClipDrawsQuickly() {
        // Twenty subjects with a point every 200 ms for ten minutes. A frame must stay far inside 16 ms.
        val subjects = (0 until 20).map { subject("m$it") }
        val paths = subjects.mapIndexed { index, s ->
            EventPath(s.id, index, false, 0, 600_000, null, listOf(EventPathPiece(null, (0 until 3000).map {
                val x = (it % 500) / 600f
                point(it * 200, x, index / 25f, x + 0.1f, index / 25f + 0.15f)
            })))
        }
        val drawing = eventDrawing(EventOverlay(report.id, "porch", "ready", paths), report.copy(subjects = subjects)) { it }
        val zoom = view(1600, 900, 32f / 9)
        val bitmap = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val painter = EventPainter(2f, 2f)
        val frame = zoom.frame()
        fun frames(count: Int, layers: Int): Long {
            val started = System.nanoTime()
            repeat(count) {
                painter.draw(canvas, drawing, frame.left, frame.top, frame.width, frame.height, 1600f, 300_000L + it * 33, layers, null)
            }
            return (System.nanoTime() - started) / count / 1000
        }
        frames(20, all)
        // Finding and drawing twenty boxes is a search, whatever the clip's length.
        val boxes = frames(200, EventLayer.Boxes.bit)
        assertTrue("boxes took $boxes µs a frame", boxes < 4_000)
        println("overlay frame: boxes $boxes µs, with half of twenty ten-minute paths ${frames(50, all)} µs (software canvas)")
    }
}
