package org.maeneko.senawg.core.qr

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Test

/** The series as Amnezia writes it (qrCodeUtils::generateQrCodeImageSeries), for a payload cut into [size]-byte slices. */
private fun series(payload: ByteArray, size: Int = 850): List<String> {
    val count = (payload.size + size - 1) / size
    return (0 until count).map { i ->
        val slice = payload.copyOfRange(i * size, minOf(payload.size, (i + 1) * size))
        val out = java.io.ByteArrayOutputStream()
        out.write(1984 shr 8); out.write(1984 and 0xff); out.write(count); out.write(i)
        out.write(slice.size ushr 24); out.write(slice.size ushr 16); out.write(slice.size ushr 8); out.write(slice.size)
        out.write(slice)
        Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }
}

class QrKeyTest {
    private val payload = ByteArray(2000) { (it * 7 + 3).toByte() }
    private val expected = "vpn://" + Base64.getUrlEncoder().withoutPadding().encodeToString(payload)

    @Test fun wholeLinksAreDoneAtOnce() {
        assertEquals(QrProgress.Done("vpn://AAAA"), QrKeyAssembler().add("  vpn://AAAA\n"))
        assertEquals(QrProgress.Done("sen://AAAA#ma7_x"), QrKeyAssembler().add("sen://AAAA#ma7_x"))
        assertEquals(QrProgress.Done("[Interface]\nAddress = 10.0.0.2/32"), QrKeyAssembler().add("[Interface]\nAddress = 10.0.0.2/32"))
    }

    @Test fun aSeriesIsPutTogetherInAnyOrder() {
        val codes = series(payload)
        assertEquals(3, codes.size)
        val a = QrKeyAssembler()
        assertEquals(QrProgress.Partial(1, 3), a.add(codes[2]))
        assertEquals(QrProgress.Partial(1, 3), a.add(codes[2])) // the same piece again counts once
        assertEquals(QrProgress.Partial(2, 3), a.add(codes[0]))
        assertEquals(QrProgress.Done(expected), a.add(codes[1]))
    }

    @Test fun aPieceThatIsTextItselfGivesTheLink() {
        val text = "vpn://AAAA-bbbb"
        val codes = series(text.toByteArray(), 6)
        val b = QrKeyAssembler()
        codes.dropLast(1).forEach { b.add(it) }
        assertEquals(QrProgress.Done(text), b.add(codes.last()))
    }

    @Test fun otherCodesAndOtherSeriesAreIgnored() {
        val a = QrKeyAssembler()
        assertEquals(QrProgress.Ignored, a.add("https://example.com/menu"))
        assertEquals(QrProgress.Ignored, a.add("WIFI:T:WPA;S:cafe;P:secret;;"))
        assertEquals(QrProgress.Ignored, a.add("AAAAAAAAAAAA"))
        a.add(series(payload)[0])
        assertEquals(QrProgress.Ignored, a.add(series(ByteArray(900) { 1 })[0])) // 2 pieces, not 3
    }

    @Test fun aBrokenLengthIsIgnored() {
        val broken = series(payload)[0].dropLast(8)
        assertEquals(QrProgress.Ignored, QrKeyAssembler().add(broken))
    }

    @Test fun aSingleCodeSeriesIsDone() {
        val small = ByteArray(100) { it.toByte() }
        assertEquals(QrProgress.Done("vpn://" + Base64.getUrlEncoder().withoutPadding().encodeToString(small)), QrKeyAssembler().add(series(small).single()))
    }
}
