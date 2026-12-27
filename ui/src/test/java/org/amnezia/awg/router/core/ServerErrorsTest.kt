package org.amnezia.awg.router.core

import org.junit.Assert.assertTrue
import org.junit.Test

class ServerErrorsTest {

    @Test
    fun translatesMissingVpnKeysPackage() {
        val message = ServerErrors.friendly("The active package does not include VPN key creation")
        assertTrue(message.contains("тариф"))
        assertTrue(message.contains("VPN-ключ"))
    }

    @Test
    fun translatesVpnKeyLimit() {
        assertTrue(ServerErrors.friendly("VPN key limit for the active package has been reached").contains("лимит"))
    }

    @Test
    fun translatesSshAuthFailure() {
        assertTrue(ServerErrors.friendly("Auth fail for methods 'password,keyboard-interactive'").contains("логин или пароль"))
    }

    @Test
    fun keepsUnknownMessageAsIs() {
        assertTrue(ServerErrors.friendly("Что-то своё").contains("Что-то своё"))
    }
}
