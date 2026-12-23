package com.detta.app.ui

import android.graphics.Color
import androidx.annotation.StyleRes
import com.detta.app.R

/**
 * Un colore del tema dell'app: [accent] è il colore principale (usato anche per
 * onda e avanzamento nella capsula), [styleRes] è lo stile che lo applica a tutta
 * l'interfaccia (colori del tema Material inclusi).
 */
data class ThemeColor(
    val id: String,
    val label: String,
    val accent: Int,
    @StyleRes val styleRes: Int,
)

/** Palette dei colori principali dell'app (Impostazioni → Tema). "rosa" è predefinito. */
object ThemeColors {
    val defaultId = "rosa"

    val all: List<ThemeColor> = listOf(
        ThemeColor("rosa", "Rosa", Color.parseColor("#F7A8CC"), R.style.Theme_Detta_Rosa),
        ThemeColor("lavanda", "Lavanda", Color.parseColor("#C3B1FF"), R.style.Theme_Detta_Lavanda),
        ThemeColor("menta", "Menta", Color.parseColor("#7FE3C4"), R.style.Theme_Detta_Menta),
        ThemeColor("azzurro", "Azzurro", Color.parseColor("#86C8FF"), R.style.Theme_Detta_Azzurro),
        ThemeColor("giallo", "Giallo", Color.parseColor("#F7D774"), R.style.Theme_Detta_Giallo),
        ThemeColor("pesca", "Pesca", Color.parseColor("#FFB48F"), R.style.Theme_Detta_Pesca),
        ThemeColor("corallo", "Corallo", Color.parseColor("#FF8F8F"), R.style.Theme_Detta_Corallo),
        ThemeColor("lime", "Lime", Color.parseColor("#C4E88A"), R.style.Theme_Detta_Lime),
    )

    fun byId(id: String?): ThemeColor = all.firstOrNull { it.id == id } ?: all.first()

    fun label(id: String?): String = byId(id).label

    fun styleRes(id: String?): Int = byId(id).styleRes
}
