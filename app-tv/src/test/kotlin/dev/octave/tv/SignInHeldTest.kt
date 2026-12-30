package dev.octave.tv

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A sign-in kept from before Octave started: once the account is chosen on Who's watching?, Home opens on the
// server's titles, with no sign-in and no note.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestSignInOctaveApp::class)
class SignInHeldTest {
    private val app = HeldSignInFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun aHeldSignInOpensHomeOnTheServersTitles() {
        compose.openAsTheAccount()

        compose.assertFocused("Play")
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Approve this TV again")).fetchSemanticsNodes().isEmpty())
        assertEquals(0, app.signIn.starts.get())
    }
}
