package com.neo.lib_call.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneRedactorTest {
  @Test
  fun shortStringsRemainUnmasked() {
    assertEquals("", "".toRedacted())
    assertEquals("0", "0".toRedacted())
    assertEquals("08", "08".toRedacted())
  }

  @Test
  fun threeToSixCharactersKeepFirstAndLast() {
    assertEquals("1*3", "123".toRedacted())
    assertEquals("1**4", "1234".toRedacted())
    assertEquals("1***5", "12345".toRedacted())
    assertEquals("1****6", "123456".toRedacted())
  }

  @Test
  fun moreThanSixCharactersKeepFirstAndLastThree() {
    assertEquals("123*567", "1234567".toRedacted())
    assertEquals("081******890", "081234567890".toRedacted())
  }
}
