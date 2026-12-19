package dev.octave.contract

import org.junit.Assert.fail
import org.junit.Test

class ProbeFailureTest {
    @Test
    fun failsWhileHoldingSecrets() {
        println("printed Authorization: Bearer printed-token-123 at https://media.example.test/m/a.m3u8?token=printedsecret")
        System.err.println("printed Cookie: session=printed-cookie")
        fail("asserted Bearer asserted-token-456 for https://media.example.test/m/b.m3u8?token=assertedsecret")
    }
}
