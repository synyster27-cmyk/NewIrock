package com.memelab.editor.text

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import androidx.core.provider.FontRequest
import androidx.core.provider.FontsContractCompat
import com.memelab.editor.R
import java.io.File

object FontManager {

    private val googleTypefaceCache = mutableMapOf<String, Typeface>()
    private val pendingGoogleRequests = mutableSetOf<String>()
    private val mainHandler = Handler(Looper.getMainLooper())

    const val DEFAULT_FONT_FAMILY = "sans-serif-black"

    val presetFonts = listOf(
        "sans-serif-black",
        "sans-serif",
        "sans-serif-condensed",
        "sans-serif-light",
        "serif",
        "serif-monospace",
        "monospace",
        "cursive"
    )

    /**
     * Requests the native Typeface counterpart for the selected Google Font.
     * Google Play services caches downloadable fonts on-device. If the device is
     * offline or the provider is unavailable, the canvas keeps using its system
     * fallback and the Compose preview also falls back through its font resolver.
     */
    fun requestGoogleTypeface(context: Context, familyKey: String, onReady: (() -> Unit)? = null) {
        if (!familyKey.startsWith("google:")) return
        val name = familyKey.removePrefix("google:")
        synchronized(this) {
            if (googleTypefaceCache.containsKey(familyKey)) {
                onReady?.let { mainHandler.post(it) }
                return
            }
            if (!pendingGoogleRequests.add(familyKey)) return
        }

        val request = FontRequest(
            "com.google.android.gms.fonts",
            "com.google.android.gms",
            "name=$name&weight=400",
            R.array.com_google_android_gms_fonts_certs
        )
        runCatching {
            FontsContractCompat.requestFont(
                context.applicationContext,
                request,
                object : FontsContractCompat.FontRequestCallback() {
                    override fun onTypefaceRetrieved(typeface: Typeface) {
                        synchronized(this@FontManager) {
                            googleTypefaceCache[familyKey] = typeface
                            pendingGoogleRequests.remove(familyKey)
                        }
                        onReady?.invoke()
                    }

                    override fun onTypefaceRequestFailed(reason: Int) {
                        synchronized(this@FontManager) { pendingGoogleRequests.remove(familyKey) }
                        // Keep the stable system fallback; a later selection may retry.
                    }
                },
                mainHandler
            )
        }.onFailure {
            synchronized(this) { pendingGoogleRequests.remove(familyKey) }
        }
    }

    fun defaultTypeface(): Typeface {
        return Typeface.create(
            DEFAULT_FONT_FAMILY,
            Typeface.BOLD
        )
    }

    fun getTypeface(
        family: String,
        bold: Boolean,
        italic: Boolean
    ): Typeface {

        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }

        val base = try {
            if (family.startsWith("google:")) {
                synchronized(this) { googleTypefaceCache[family] }
                    ?: Typeface.create(DEFAULT_FONT_FAMILY, Typeface.NORMAL)
            } else {
                val file = File(family)
                if (file.exists() && file.isFile) {
                    Typeface.createFromFile(file)
                } else {
                    Typeface.create(family, Typeface.NORMAL)
                }
            }
        } catch (_: Exception) {
            Typeface.create(
                DEFAULT_FONT_FAMILY,
                Typeface.NORMAL
            )
        }

        return Typeface.create(base, style)
    }
}