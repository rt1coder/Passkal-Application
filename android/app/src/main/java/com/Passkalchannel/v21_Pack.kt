// v21: data files ship packed (assets/lang/*.bin, search/dict.bin, cfg/push.bin): gzip, then AES-CTR.
// The build makes them from app/packed/**/*.json (task pkLang in app/build.gradle), so no readable text file is inside the app.
package com.Passkalchannel

import android.content.Context
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object LangPack {
    fun text(ctx: Context, code: String): String? = Packed.text(ctx, "lang/$code.bin")
}

/** Any packed asset (languages, the search word book, push settings): "PKL1" + IV + AES-CTR(gzip(json)). */
object Packed {
    private const val HEAD = 20

    fun text(ctx: Context, path: String): String? = try {
        val b = ctx.assets.open(path).use { it.readBytes() }
        if (b.size <= HEAD || String(b, 0, 4, Charsets.US_ASCII) != "PKL1") null
        else {
            val key = MessageDigest.getInstance("SHA-256").digest(("p" + "l|" + ctx.packageName + "|r" + "9|v" + "1").toByteArray(Charsets.UTF_8))
            val c = Cipher.getInstance("AES/CTR/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(b, 4, 16))
            val raw = c.doFinal(b, HEAD, b.size - HEAD)
            GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }.toString(Charsets.UTF_8)
        }
    } catch (e: Throwable) {
        Watch.caught(e, "v21_Pack.kt:$path")
        null
    }
}
