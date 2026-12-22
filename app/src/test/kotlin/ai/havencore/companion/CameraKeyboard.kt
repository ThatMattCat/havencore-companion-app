package ai.havencore.companion

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

// Leave touch mode in this window (including modal sheets) before requesting focus.
internal fun SemanticsNodeInteraction.cameraFocus() {
    performScrollTo()
    focusVisibleControl()
}

internal fun SemanticsNodeInteraction.focusVisibleControl() {
    assertIsDisplayed()
    val view = (fetchSemanticsNode().root as ViewRootForTest).view
    InstrumentationRegistry.getInstrumentation().runOnMainSync { view.requestFocusFromTouch() }
    performSemanticsAction(SemanticsActions.RequestFocus)
    assertIsFocused()
}

// Inspect the Text node in the unmerged tree. A clickable parent can still
// be on screen while its label is ellipsized or clipped by the scroll port.
internal fun SemanticsNodeInteraction.assertReadable(vararg intact: String) {
    val node = assertIsDisplayed().fetchSemanticsNode()
    val layouts = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    val layout = layouts.single()
    val text = layout.layoutInput.text.text
    // Compose reconstructs the semantics layout for plain text. Compare
    // the actual lines with the measured node, allowing pixel rounding.
    val report = "$text in ${node.size} with ${layout.size}"
    assertFalse(report, layout.multiParagraph.didExceedMaxLines)
    for (line in 0 until layout.lineCount) {
        assertFalse(report, layout.isLineEllipsized(line))
        assertTrue(report, layout.getLineRight(line) - layout.getLineLeft(line) <= node.size.width + 1)
        assertTrue(report, layout.getLineBottom(line) <= node.size.height + 1)
    }
    assertEquals(text, node.size.width.toFloat(), node.boundsInRoot.width, 1f)
    assertEquals(text, node.size.height.toFloat(), node.boundsInRoot.height, 1f)
    for (token in intact) {
        val start = text.indexOf(token)
        assertTrue(text, start >= 0)
        assertEquals(text, layout.getLineForOffset(start), layout.getLineForOffset(start + token.lastIndex))
    }
}

@OptIn(ExperimentalTestApi::class)
internal fun SemanticsNodeInteraction.cameraEnter() {
    cameraFocus()
    performKeyInput { pressKey(Key.Enter) }
}
