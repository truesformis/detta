package com.detta.app.ui

import android.content.Context
import com.detta.app.data.prefs
import com.detta.app.util.Permissions
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Avviso chiaro e separato prima di aprire le impostazioni di Accessibilità (requisito Google Play).
 * Il consenso viene registrato in Prefs.accessibilityConsent; senza consenso la schermata non si apre.
 * Non è mostrato insieme ad altre richieste di consenso.
 */
object AccessibilityConsent {

    fun request(c: Context) {
        val p = c.prefs
        if (p.accessibilityConsent) {
            Permissions.openAccessibilitySettings(c)
            return
        }
        MaterialAlertDialogBuilder(c)
            .setTitle("Prima di attivare Accessibilità")
            .setMessage(
                "Detta usa il servizio di Accessibilità di Android per:\n\n" +
                    "• sapere quale app è in primo piano e se c'è un campo di testo attivo, così la bolla compare solo dove serve e rispetta il filtro app;\n" +
                    "• inserire il testo dettato nel campo attivo, al cursore, tramite incolla;\n" +
                    "• se il campo rifiuta l'incolla, leggere il testo già presente nel campo per riscriverlo con il testo dettato (non nei campi password).\n\n" +
                    "Detta non legge il contenuto dello schermo, non legge le password e non invia dati: voce e testi restano sul telefono. Puoi togliere il consenso in qualsiasi momento disattivando il servizio in Impostazioni Android → Accessibilità.\n\n" +
                    "Toccando «Accetto» si aprono le impostazioni di Accessibilità: attiva «Detta · inserimento testo».",
            )
            .setPositiveButton("Accetto") { _, _ ->
                p.accessibilityConsentAt = System.currentTimeMillis()
                p.accessibilityConsent = true
                Permissions.openAccessibilitySettings(c)
            }
            .setNegativeButton("Non ora", null)
            .show()
    }
}
