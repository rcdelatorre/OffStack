package com.example.core.domain.util

/**
 * Pure Kotlin International Morse Code encoder and timing sequence generator
 * used to drive both LED torch pulses and CW audio beacons.
 */
object MorseCodec {

    private val charToMorse: Map<Char, String> = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..",
        'E' to ".", 'F' to "..-.", 'G' to "--.", 'H' to "....",
        'I' to "..", 'J' to ".---", 'K' to "-.-", 'L' to ".-..",
        'M' to "--", 'N' to "-.", 'O' to "---", 'P' to ".--.",
        'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-",
        'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-",
        'Y' to "-.--", 'Z' to "--..",
        '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--",
        '4' to "....-", '5' to ".....", '6' to "-....", '7' to "--...",
        '8' to "---..", '9' to "----.",
        '.' to ".-.-.-", ',' to "--..--", '?' to "..--..", '/' to "-..-.",
    )

    /** Represents a single ON/OFF pulse step during Morse transmission. */
    data class Pulse(
        val isSignalOn: Boolean,
        val durationMillis: Long,
    )

    /** Encodes alphanumeric text into readable dot-dash Morse notation. */
    fun encode(input: String): String {
        return input
            .uppercase()
            .trim()
            .split(Regex("\\s+"))
            .map { word -> word.mapNotNull { char -> charToMorse[char] } }
            .filter { encodedChars -> encodedChars.isNotEmpty() }
            .joinToString(separator = " / ") { encodedChars ->
                encodedChars.joinToString(separator = " ")
            }
    }

    /**
     * Converts a message into timed ON/OFF pulses using standard PARIS timing
     * where one dot equals [unitMillis].
     */
    fun toPulseSequence(input: String, unitMillis: Long = 110L): List<Pulse> {
        val safeUnit = unitMillis.coerceAtLeast(1L)
        val pulses = mutableListOf<Pulse>()
        val encodedWords = input
            .uppercase()
            .trim()
            .split(Regex("\\s+"))
            .map { word -> word.mapNotNull { char -> charToMorse[char] } }
            .filter { encodedChars -> encodedChars.isNotEmpty() }

        encodedWords.forEachIndexed { wordIndex, encodedChars ->
            encodedChars.forEachIndexed { charIndex, code ->
                code.forEachIndexed { symbolIndex, symbol ->
                    val onDuration = if (symbol == '.') safeUnit else safeUnit * 3L
                    pulses.add(Pulse(isSignalOn = true, durationMillis = onDuration))

                    if (symbolIndex < code.lastIndex) {
                        pulses.add(Pulse(isSignalOn = false, durationMillis = safeUnit))
                    }
                }

                if (charIndex < encodedChars.lastIndex) {
                    pulses.add(Pulse(isSignalOn = false, durationMillis = safeUnit * 3L))
                }
            }

            if (wordIndex < encodedWords.lastIndex) {
                pulses.add(Pulse(isSignalOn = false, durationMillis = safeUnit * 7L))
            }
        }

        return pulses
    }
}
