package org.maeneko.senawg.vpn

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpSenTransportTest {
    @Test fun aDeniedBindingToTheNetworkIsRecognised() {
        assertTrue(bindingDenied(IOException("Binding socket to network 107 failed: EPERM (Operation not permitted)")))
    }

    @Test fun otherFailuresAreNot() {
        assertFalse(bindingDenied(IOException("Connection timed out")))
        assertFalse(bindingDenied(IOException("Binding socket to network 107 failed: ENETUNREACH")))
        assertFalse(bindingDenied(IOException()))
    }
}
