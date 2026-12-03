package com.neo.lib_call.util

/**
 * Masks the middle characters of a phone number while keeping short prefixes and suffixes visible.
 */
internal fun String.toRedacted(): String {
  val length = this.length
  return when {
    // Jika terlalu pendek (0 - 2 karakter), tidak ada bagian tengah yang bisa disensor
    length <= 2 -> this

    // Jika 6 karakter atau kurang (3 - 6 karakter): 1 awal + (*) + 1 akhir
    length <= 6 -> {
      val start = this.take(1)
      val end = this.takeLast(1)
      val masked = "*".repeat(length - 2)
      "$start$masked$end"
    }

    // Jika lebih dari 6 karakter: 3 awal + (*) + 3 akhir
    else -> {
      val start = this.take(3)
      val end = this.takeLast(3)
      val masked = "*".repeat(length - 6)
      "$start$masked$end"
    }
  }
}
