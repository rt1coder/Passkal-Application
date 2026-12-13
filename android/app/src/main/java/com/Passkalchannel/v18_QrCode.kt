// v18: QR codes, made on the phone (no library). Byte mode, versions 1-40, the 4 error-correction
// levels, all 8 masks scored the standard way. Follows ISO/IEC 18004 (same steps as Project Nayuki's
// reference QR generator, MIT licence).
package com.Passkalchannel

class QrMatrix(val size: Int, private val dark: BooleanArray, private val func: BooleanArray) {
    fun at(x: Int, y: Int): Boolean = x in 0 until size && y in 0 until size && dark[y * size + x]

    /** Part of a fixed pattern (finder / timing / alignment / format), not data. */
    fun fixed(x: Int, y: Int): Boolean = func[y * size + x]

    /** Inside one of the three big corner squares (drawn rounded on their own). */
    fun inFinder(x: Int, y: Int): Boolean = (x < 7 && y < 7) || (x >= size - 7 && y < 7) || (x < 7 && y >= size - 7)
}

object QrCode {
    const val L = 0
    const val M = 1
    const val Q = 2
    const val H = 3

    private val ECC_PER_BLOCK = arrayOf(
        intArrayOf(-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
        intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28),
        intArrayOf(-1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
        intArrayOf(-1, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
    )
    private val BLOCKS = arrayOf(
        intArrayOf(-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25),
        intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49),
        intArrayOf(-1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68),
        intArrayOf(-1, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81),
    )
    // Format bits for L, M, Q, H.
    private val FORMAT = intArrayOf(1, 0, 3, 2)

    /** [text] as UTF-8 in byte mode, the smallest version that fits at level [ecc]. */
    fun encode(text: String, ecc: Int = Q): QrMatrix {
        val data = text.toByteArray(Charsets.UTF_8)
        var ver = 1
        while (true) {
            val countBits = if (ver <= 9) 8 else 16
            val need = 4 + countBits + data.size * 8
            if (need <= dataCodewords(ver, ecc) * 8) break
            ver++
            require(ver <= 40) { "too long" }
        }
        val cap = dataCodewords(ver, ecc) * 8
        val bits = ArrayList<Boolean>(cap)
        fun put(v: Int, n: Int) { for (i in n - 1 downTo 0) bits.add(((v ushr i) and 1) != 0) }
        put(4, 4)
        put(data.size, if (ver <= 9) 8 else 16)
        data.forEach { put(it.toInt() and 0xFF, 8) }
        put(0, minOf(4, cap - bits.size))
        put(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < cap) {
            put(pad, 8)
            pad = pad xor 0xEC xor 0x11
        }
        val words = IntArray(bits.size / 8)
        for (i in bits.indices) if (bits[i]) words[i ushr 3] = words[i ushr 3] or (1 shl (7 - (i and 7)))
        return Builder(ver, ecc).build(interleave(words, ver, ecc))
    }

    private fun rawModules(ver: Int): Int {
        var r = (16 * ver + 128) * ver + 64
        if (ver >= 2) {
            val n = ver / 7 + 2
            r -= (25 * n - 10) * n - 55
            if (ver >= 7) r -= 36
        }
        return r
    }

    private fun dataCodewords(ver: Int, ecc: Int): Int = rawModules(ver) / 8 - ECC_PER_BLOCK[ecc][ver] * BLOCKS[ecc][ver]

    private fun interleave(data: IntArray, ver: Int, ecc: Int): IntArray {
        val numBlocks = BLOCKS[ecc][ver]
        val eccLen = ECC_PER_BLOCK[ecc][ver]
        val raw = rawModules(ver) / 8
        val numShort = numBlocks - raw % numBlocks
        val shortLen = raw / numBlocks
        val div = rsDivisor(eccLen)
        val blocks = ArrayList<IntArray>()
        var k = 0
        for (i in 0 until numBlocks) {
            val len = shortLen - eccLen + (if (i < numShort) 0 else 1)
            val dat = data.copyOfRange(k, k + len)
            k += len
            val rem = rsRemainder(dat, div)
            val block = IntArray(shortLen + 1)
            dat.copyInto(block, 0)
            // Short blocks: one empty slot before the error-correction bytes (skipped below).
            rem.copyInto(block, shortLen + 1 - eccLen)
            blocks.add(block)
        }
        val out = ArrayList<Int>(raw)
        for (i in 0 until shortLen + 1) {
            for (j in blocks.indices) {
                if (i != shortLen - eccLen || j >= numShort) out.add(blocks[j][i])
            }
        }
        return out.toIntArray()
    }

    private fun gfMul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z and 0xFF
    }

    private fun rsDivisor(degree: Int): IntArray {
        val r = IntArray(degree)
        r[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in r.indices) {
                r[j] = gfMul(r[j], root)
                if (j + 1 < r.size) r[j] = r[j] xor r[j + 1]
            }
            root = gfMul(root, 0x02)
        }
        return r
    }

    private fun rsRemainder(data: IntArray, div: IntArray): IntArray {
        val r = IntArray(div.size)
        for (b in data) {
            val factor = b xor r[0]
            for (i in 0 until r.size - 1) r[i] = r[i + 1]
            r[r.size - 1] = 0
            for (i in r.indices) r[i] = r[i] xor gfMul(div[i], factor)
        }
        return r
    }

    private class Builder(val ver: Int, val ecc: Int) {
        val size = ver * 4 + 17
        val dark = BooleanArray(size * size)
        val func = BooleanArray(size * size)

        fun set(x: Int, y: Int, d: Boolean) {
            dark[y * size + x] = d
            func[y * size + x] = true
        }

        fun build(codewords: IntArray): QrMatrix {
            for (i in 0 until size) {
                set(6, i, i % 2 == 0)
                set(i, 6, i % 2 == 0)
            }
            finder(3, 3)
            finder(size - 4, 3)
            finder(3, size - 4)
            val pos = alignPositions()
            val n = pos.size
            for (i in 0 until n) for (j in 0 until n) {
                if ((i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0)) continue
                align(pos[i], pos[j])
            }
            format(0)
            version()
            place(codewords)
            // Every mask, scored; the best one stays.
            var best = 0
            var bestScore = Int.MAX_VALUE
            for (m in 0 until 8) {
                mask(m)
                format(m)
                val p = penalty()
                if (p < bestScore) {
                    bestScore = p
                    best = m
                }
                mask(m)
            }
            mask(best)
            format(best)
            return QrMatrix(size, dark, func)
        }

        fun finder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                val x = cx + dx
                val y = cy + dy
                if (x in 0 until size && y in 0 until size) set(x, y, d != 2 && d != 4)
            }
        }

        fun align(cx: Int, cy: Int) {
            for (dy in -2..2) for (dx in -2..2) set(cx + dx, cy + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
        }

        fun alignPositions(): IntArray {
            if (ver == 1) return IntArray(0)
            val n = ver / 7 + 2
            val step = if (ver == 32) 26 else (ver * 4 + n * 2 + 1) / (n * 2 - 2) * 2
            val r = IntArray(n)
            r[0] = 6
            var p = size - 7
            for (i in n - 1 downTo 1) {
                r[i] = p
                p -= step
            }
            return r
        }

        fun bit(v: Int, i: Int) = ((v ushr i) and 1) != 0

        fun format(m: Int) {
            val data = (FORMAT[ecc] shl 3) or m
            var rem = data
            for (i in 0 until 10) rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
            val bits = ((data shl 10) or rem) xor 0x5412
            for (i in 0..5) set(8, i, bit(bits, i))
            set(8, 7, bit(bits, 6))
            set(8, 8, bit(bits, 7))
            set(7, 8, bit(bits, 8))
            for (i in 9 until 15) set(14 - i, 8, bit(bits, i))
            for (i in 0 until 8) set(size - 1 - i, 8, bit(bits, i))
            for (i in 8 until 15) set(8, size - 15 + i, bit(bits, i))
            set(8, size - 8, true)
        }

        fun version() {
            if (ver < 7) return
            var rem = ver
            for (i in 0 until 12) rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
            val bits = (ver shl 12) or rem
            for (i in 0 until 18) {
                val b = bit(bits, i)
                val a = size - 11 + i % 3
                val c = i / 3
                set(a, c, b)
                set(c, a, b)
            }
        }

        fun place(data: IntArray) {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) {
                    for (j in 0..1) {
                        val x = right - j
                        val up = ((right + 1) and 2) == 0
                        val y = if (up) size - 1 - vert else vert
                        if (!func[y * size + x] && i < data.size * 8) {
                            dark[y * size + x] = bit(data[i ushr 3], 7 - (i and 7))
                            i++
                        }
                    }
                }
                right -= 2
            }
        }

        fun mask(m: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                val inv = when (m) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                val k = y * size + x
                if (inv && !func[k]) dark[k] = !dark[k]
            }
        }

        fun d(x: Int, y: Int) = dark[y * size + x]

        /** The standard score: long runs, 2x2 blocks, finder look-alikes, dark/light balance. */
        fun penalty(): Int {
            var p = 0
            for (line in 0 until 2) {
                for (a in 0 until size) {
                    var run = 1
                    for (b in 1 until size) {
                        val cur = if (line == 0) d(b, a) else d(a, b)
                        val prev = if (line == 0) d(b - 1, a) else d(a, b - 1)
                        if (cur == prev) {
                            run++
                        } else {
                            if (run >= 5) p += 3 + (run - 5)
                            run = 1
                        }
                    }
                    if (run >= 5) p += 3 + (run - 5)
                    // 1:1:3:1:1 with 4 light on one side.
                    for (b in 0..size - 11) {
                        val v = IntArray(11) { k -> if (if (line == 0) d(b + k, a) else d(a, b + k)) 1 else 0 }
                        val f1 = intArrayOf(1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0)
                        val f2 = intArrayOf(0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1)
                        if (v.contentEquals(f1) || v.contentEquals(f2)) p += 40
                    }
                }
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = d(x, y)
                if (c == d(x + 1, y) && c == d(x, y + 1) && c == d(x + 1, y + 1)) p += 3
            }
            val darkCount = dark.count { it }
            val total = size * size
            val k = (kotlin.math.abs(darkCount * 20 - total * 10) + total - 1) / total - 1
            p += maxOf(0, k) * 10
            return p
        }
    }
}
