package dev.octave.tv

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A sign-in kept from before Octave started: once the account is chosen on Choose an account, Home opens on the
// server's titles, with no sign-in and no note.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = HeldSignInApp::class)
class SignInHeldTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun aHeldSignInOpensHomeOnTheServersTitles() {
        compose.openAsTheAccount()

        compose.assertFocused("The Quiet Coast")
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Approve this TV again")).fetchSemanticsNodes().isEmpty())
        assertEquals(0, ApplicationProvider.getApplicationContext<HeldSignInApp>().signIn.starts.get())
    }

    // The server names no account, so the account button shows the account icon, never an invented initial.
    @Test
    fun theAccountButtonNamesNoInventedPerson() {
        compose.openAsTheAccount()

        compose.onNode(hasContentDescription("Account")).assertExists()
        assertTrue(compose.onAllNodes(hasText("R")).fetchSemanticsNodes().isEmpty())
    }
}
