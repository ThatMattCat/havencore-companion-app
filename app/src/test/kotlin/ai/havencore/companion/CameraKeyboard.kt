package ai.havencore.companion

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry

// Leave touch mode in this window (including modal sheets) before requesting focus.
internal fun SemanticsNodeInteraction.cameraFocus() {
    performScrollTo().assertIsDisplayed()
    val view = (fetchSemanticsNode().root as ViewRootForTest).view
    InstrumentationRegistry.getInstrumentation().runOnMainSync { view.requestFocusFromTouch() }
    performSemanticsAction(SemanticsActions.RequestFocus)
    assertIsFocused()
}

@OptIn(ExperimentalTestApi::class)
internal fun SemanticsNodeInteraction.cameraEnter() {
    cameraFocus()
    performKeyInput { pressKey(Key.Enter) }
}
