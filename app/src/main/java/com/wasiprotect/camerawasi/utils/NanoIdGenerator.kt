package com.wasiprotect.camerawasi.utils

import java.security.SecureRandom

object NanoIdGenerator {
    private val DEFAULT_ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private val random = SecureRandom()

    /**
     * Generate a URL-safe Nano ID with given size (e.g. 21)
     */
    fun randomNanoId(size: Int = 21, alphabet: String = DEFAULT_ALPHABET): String {
        val id = StringBuilder(size)
        val alpha = alphabet
        val mask = (1 shl (32 - Integer.numberOfLeadingZeros(alpha.length - 1))) - 1
        while (id.length < size) {
            val r = random.nextInt().toInt() and mask
            if (r < alpha.length) {
                id.append(alpha[r])
            }
        }
        return id.toString()
    }
}

