package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP

// The sign-in, walked against the debug build's stand-in sign-in, whose behaviour each address's first label chooses.
// Written from the approved TV sign-in frames' table of keys, focus and Back, with its own copy of the names. Every
// screen but the code's own refusals is reached; nothing here is approved, so the walk ends on the address step.
internal sealed interface WalkStep {
    // A single tap and what must have focus after it.
    data class Tap(val key: Int, val expected: Expected) : WalkStep

    // Typed into the field, replacing what is there: not a remote press, so not counted.
    data class Type(val words: String) : WalkStep
}

private const val BUTTON_HEIGHT = 36

// The field is drawn 44 dp tall, inside the 48 dp touch target Android reports.
private val field = Expected.Control("Server address", height = 44)
private val continueButton = button("Continue")
private val newCode = button("New code")
private val otherServer = button("Use another server")
private val tryAgain = button("Try again")
private val connecting = button("Connecting…")
private val changeAddress = button("Change the address")
private val carryOn = button("Continue anyway")

// A server the stand-in sign-in answers slowly, so Connecting holds its own screen while it is walked.
private const val SLOW_ADDRESS = "slow.example.com"

// The sign-in opens with the field focused.
internal val SIGN_IN_OPENING: Expected = field

private fun button(name: String) = Expected.Control(name, height = BUTTON_HEIGHT, lift = LIFT_BUTTON)

private fun tap(key: Int, expected: Expected) = WalkStep.Tap(key, expected)

// From the field: the address, then Continue.
private fun continueWith(address: String, expected: Expected) = listOf(
    WalkStep.Type(address),
    tap(KEYCODE_DPAD_DOWN, continueButton),
    tap(KEYCODE_DPAD_CENTER, expected),
)

internal fun signInWalk(): List<WalkStep> = buildList {
    // The address step: the field and Continue, nothing either side.
    add(tap(KEYCODE_DPAD_DOWN, continueButton))
    add(tap(KEYCODE_DPAD_DOWN, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    add(tap(KEYCODE_DPAD_UP, field))
    add(tap(KEYCODE_DPAD_LEFT, field))
    add(tap(KEYCODE_DPAD_RIGHT, field))
    // The code: New code and Use another server, side by side; a new code keeps focus.
    addAll(continueWith("media.example.com", newCode))
    add(tap(KEYCODE_DPAD_UP, newCode))
    add(tap(KEYCODE_DPAD_DOWN, newCode))
    add(tap(KEYCODE_DPAD_LEFT, newCode))
    add(tap(KEYCODE_DPAD_RIGHT, otherServer))
    add(tap(KEYCODE_DPAD_RIGHT, otherServer))
    add(tap(KEYCODE_DPAD_UP, otherServer))
    add(tap(KEYCODE_DPAD_LEFT, newCode))
    add(tap(KEYCODE_DPAD_CENTER, newCode))
    add(tap(KEYCODE_DPAD_RIGHT, otherServer))
    // Use another server returns to the address, its address filled in: Continue is in front, Up reaches the field.
    add(tap(KEYCODE_DPAD_CENTER, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    // Back from the code, the same.
    addAll(continueWith("media.example.com", newCode))
    add(tap(KEYCODE_BACK, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    // A slow server holds Connecting: its own control takes focus, the keys stay on it, and Back returns to the
    // address, filled in.
    addAll(continueWith(SLOW_ADDRESS, connecting))
    add(tap(KEYCODE_DPAD_DOWN, connecting))
    add(tap(KEYCODE_DPAD_UP, connecting))
    add(tap(KEYCODE_DPAD_LEFT, connecting))
    add(tap(KEYCODE_DPAD_RIGHT, connecting))
    add(tap(KEYCODE_BACK, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    // Plain http at home: the warning, Change the address focused, Continue anyway beside it.
    addAll(continueWith("http://192.168.1.20", changeAddress))
    add(tap(KEYCODE_DPAD_RIGHT, carryOn))
    add(tap(KEYCODE_DPAD_RIGHT, carryOn))
    add(tap(KEYCODE_DPAD_DOWN, carryOn))
    add(tap(KEYCODE_DPAD_UP, carryOn))
    add(tap(KEYCODE_DPAD_LEFT, changeAddress))
    add(tap(KEYCODE_DPAD_LEFT, changeAddress))
    // Back from the warning is the address, filled in.
    add(tap(KEYCODE_BACK, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    add(tap(KEYCODE_DPAD_DOWN, continueButton))
    // Continue again brings the warning back; Change the address returns to the address, and Continue anyway goes on
    // to the code the server is waiting to approve.
    add(tap(KEYCODE_DPAD_CENTER, changeAddress))
    add(tap(KEYCODE_DPAD_CENTER, continueButton))
    add(tap(KEYCODE_DPAD_CENTER, changeAddress))
    add(tap(KEYCODE_DPAD_RIGHT, carryOn))
    add(tap(KEYCODE_DPAD_CENTER, newCode))
    add(tap(KEYCODE_BACK, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    // Plain http anywhere else: refused under the field, which keeps focus.
    addAll(continueWith("http://media.example.com", field))
    // No answer: Try again focused, then Change the address.
    addAll(continueWith("unreachable.example.com", tryAgain))
    add(tap(KEYCODE_DPAD_DOWN, changeAddress))
    add(tap(KEYCODE_DPAD_UP, tryAgain))
    add(tap(KEYCODE_DPAD_CENTER, tryAgain))
    add(tap(KEYCODE_DPAD_DOWN, changeAddress))
    add(tap(KEYCODE_DPAD_CENTER, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    // A server that can't sign in TVs, and one that wants an update: Try again, then Use another server beside it.
    addAll(continueWith("old.example.com", tryAgain))
    add(tap(KEYCODE_DPAD_DOWN, tryAgain))
    add(tap(KEYCODE_DPAD_RIGHT, otherServer))
    add(tap(KEYCODE_DPAD_UP, otherServer))
    add(tap(KEYCODE_DPAD_LEFT, tryAgain))
    add(tap(KEYCODE_BACK, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    addAll(continueWith("update.example.com", tryAgain))
    add(tap(KEYCODE_DPAD_RIGHT, otherServer))
    add(tap(KEYCODE_DPAD_CENTER, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    // Busy before a code: only Use another server.
    addAll(continueWith("busy.example.com", otherServer))
    add(tap(KEYCODE_DPAD_UP, otherServer))
    add(tap(KEYCODE_DPAD_DOWN, otherServer))
    add(tap(KEYCODE_BACK, continueButton))
    add(tap(KEYCODE_DPAD_UP, field))
    // An approval page the TV won't link: the code, New code focused.
    addAll(continueWith("plain.example.com", newCode))
    add(tap(KEYCODE_DPAD_RIGHT, otherServer))
    add(tap(KEYCODE_DPAD_CENTER, continueButton))
}
