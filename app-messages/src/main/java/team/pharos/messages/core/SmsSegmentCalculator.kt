package team.pharos.messages.core

/**
 * Pure-Kotlin SMS encoding detector and segment calculator following GSM 03.38 rules.
 *
 * GSM-7 limits: 160 septets for a single SMS, 153 septets per segment for multipart.
 * UCS-2 limits: 70 UTF-16 code units for a single SMS, 67 per segment for multipart.
 * Empty input reports 0 segments with 160 remaining GSM-7 septets.
 */
object SmsSegmentCalculator {
    const val GSM_7_SINGLE_LIMIT: Int = 160
    const val GSM_7_MULTIPART_LIMIT: Int = 153
    const val UCS_2_SINGLE_LIMIT: Int = 70
    const val UCS_2_MULTIPART_LIMIT: Int = 67

    private val GSM_7_BASIC: Set<Char> = buildSet {
        addAll('A'..'Z')
        addAll('a'..'z')
        addAll('0'..'9')
        val punctuationAndSymbols = "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./:;<=>?¡ÄÖÑÜ§¿äöñüà"
        for (ch in punctuationAndSymbols) {
            add(ch)
        }
    }

    private val GSM_7_EXTENDED: Set<Char> = setOf(
        '^',
        '{',
        '}',
        '\\',
        '[',
        '~',
        ']',
        '|',
        '€',
        '\u000C',
    )

    fun calculate(text: String): SmsSegmentInfo {
        if (text.isEmpty()) {
            return SmsSegmentInfo(
                encoding = SmsEncoding.GSM_7,
                charCount = 0,
                unitCount = 0,
                segments = 0,
                remainingInSegment = GSM_7_SINGLE_LIMIT,
            )
        }

        val charCount = text.codePointCount(0, text.length)
        val gsmSeptets = countGsm7SeptetsOrNull(text)
        return if (gsmSeptets != null) {
            buildSegmentInfo(
                encoding = SmsEncoding.GSM_7,
                charCount = charCount,
                unitCount = gsmSeptets,
                singleLimit = GSM_7_SINGLE_LIMIT,
                multipartLimit = GSM_7_MULTIPART_LIMIT,
            )
        } else {
            buildSegmentInfo(
                encoding = SmsEncoding.UCS_2,
                charCount = charCount,
                unitCount = text.length,
                singleLimit = UCS_2_SINGLE_LIMIT,
                multipartLimit = UCS_2_MULTIPART_LIMIT,
            )
        }
    }

    private fun countGsm7SeptetsOrNull(text: String): Int? {
        var septets = 0
        for (ch in text) {
            when (ch) {
                in GSM_7_BASIC -> septets += 1
                in GSM_7_EXTENDED -> septets += 2
                else -> return null
            }
        }
        return septets
    }

    private fun buildSegmentInfo(
        encoding: SmsEncoding,
        charCount: Int,
        unitCount: Int,
        singleLimit: Int,
        multipartLimit: Int,
    ): SmsSegmentInfo {
        if (unitCount <= singleLimit) {
            return SmsSegmentInfo(
                encoding = encoding,
                charCount = charCount,
                unitCount = unitCount,
                segments = 1,
                remainingInSegment = singleLimit - unitCount,
            )
        }
        val segments = (unitCount + multipartLimit - 1) / multipartLimit
        val capacity = segments * multipartLimit
        return SmsSegmentInfo(
            encoding = encoding,
            charCount = charCount,
            unitCount = unitCount,
            segments = segments,
            remainingInSegment = capacity - unitCount,
        )
    }
}
