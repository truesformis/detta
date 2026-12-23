package com.detta.app.asr

import com.detta.app.update.UpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextCleanerTest {

    @Test
    fun selfCorrectionExample() {
        assertEquals(
            "Vorrei andare al mare domenica.",
            TextCleaner.clean("Vorrei andare al mare sabato, scusa no domenica."),
        )
    }

    @Test
    fun selfCorrectionWithPauseVariants() {
        assertEquals("Prendi il pane.", TextCleaner.clean("Prendi il latte, no scusa, il pane."))
        assertEquals("Domani vado a Milano.", TextCleaner.clean("Domani vado a Roma, anzi a Milano."))
        assertEquals("Il meeting è alle quattro.", TextCleaner.clean("Il meeting è alle tre, pardon, alle quattro."))
        assertEquals("È bellissimo.", TextCleaner.clean("È bello, anzi bellissimo."))
    }

    @Test
    fun selfCorrectionRealisticPunctuation() {
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato, scusa, no, domenica."))
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato, scusa, no. Domenica."))
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato, scusa no... domenica."))
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato, scusa, no\u00A0domenica."))
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato scusa, no, domenica."))
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato, scusa. Domenica."))
    }

    @Test
    fun misheardScusaFromRealModels() {
        // Testi grezzi osservati con Parakeet V3 e Whisper Tiny su voce sintetica.
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato, Cusa? No, domenica."))
        assertEquals("Vorrei andare al mare domenica.", TextCleaner.clean("Vorrei andare al mare sabato, cosa? no domenica."))
        assertEquals("Allora, vorrei un caffè.", TextCleaner.clean("Em, allora, vorrei un caffè."))
    }

    @Test
    fun moreRepairMarkers() {
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado a Roma, intendevo a Milano."))
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado a Roma, volevo dire a Milano."))
        assertEquals("Il meeting è alle quattro.", TextCleaner.clean("Il meeting è alle tre, no aspetta, alle quattro."))
        assertEquals("Prendi il pane.", TextCleaner.clean("Prendi il latte, scusami, il pane."))
        assertEquals("Prendi il pane.", TextCleaner.clean("Prendi il latte, scusi, il pane."))
        assertEquals("Il meeting è alle quattro.", TextCleaner.clean("Il meeting è alle tre, mi correggo, alle quattro."))
    }

    @Test
    fun anziReinforcementIsKept() {
        assertEquals("Non mi piace, anzi lo odio.", TextCleaner.clean("Non mi piace, anzi lo odio."))
    }

    @Test
    fun scusaAtSentenceStartIsKept() {
        assertEquals("Scusa, puoi ripetere?", TextCleaner.clean("Scusa, puoi ripetere?"))
        assertEquals("Non lo so. Scusa, puoi ripetere?", TextCleaner.clean("Non lo so. Scusa, puoi ripetere?"))
    }

    @Test
    fun fillersAreRemoved() {
        assertEquals("Allora, vorrei un caffè.", TextCleaner.clean("Ehm, allora, uhm, vorrei un caffè."))
        assertEquals("Sì.", TextCleaner.clean("Uhm, sì."))
        assertEquals("Non lo so.", TextCleaner.clean("Praticamente, non lo so."))
        assertEquals("Non lo so, forse.", TextCleaner.clean("Non lo so, cioè, forse."))
    }

    @Test
    fun stuttersAreCollapsed() {
        assertEquals("Ieri sono andato al mare.", TextCleaner.clean("Ieri ieri ieri sono andato al mare."))
    }

    @Test
    fun punctuationAndCapitals() {
        assertEquals("Ciao, come stai?", TextCleaner.clean("ciao , come stai ?"))
        assertEquals("Cosa fai", TextCleaner.clean("cosa fai"))
        assertEquals("Prima frase. Seconda frase!", TextCleaner.clean("prima frase.seconda frase!"))
    }

    @Test
    fun normalTextIsUnchanged() {
        assertEquals("Questa è una frase normale.", TextCleaner.clean("Questa è una frase normale."))
    }

    @Test
    fun naturalCorrectionsWithNo() {
        assertEquals("Mi piacerebbe molto andare al mare questa domenica.", TextCleaner.clean("Mi piacerebbe molto andare al mare questo sabato, anzi no scusa domenica."))
        assertEquals("Mi piacerebbe molto andare al mare questa domenica.", TextCleaner.clean("Mi piacerebbe molto andare al mare questo sabato, anzi no, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, no, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato no domenica."))
        assertEquals("Andiamo al mare questa domenica.", TextCleaner.clean("Andiamo al mare questo sabato, no, domenica."))
        assertEquals("Andiamo al mare questa domenica.", TextCleaner.clean("Andiamo al mare questo sabato, no, questa domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, no no, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, anzi domenica."))
        assertEquals("Andiamo al mare domenica prossima.", TextCleaner.clean("Andiamo al mare sabato, anzi domenica prossima."))
        assertEquals("Andiamo al mare questa domenica.", TextCleaner.clean("Andiamo al mare questo sabato, anzi, domenica."))
    }

    @Test
    fun naturalCorrectionsWithPausesAndAcrossSentences() {
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, no, aspetta, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, aspetta, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, aspetta un attimo, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, no, un attimo, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato... no, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato. No, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato. Scusa, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato. Anzi, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, scusa, no, aspetta, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato, no, scusa, aspetta, domenica."))
        assertEquals("Andiamo al mare domenica.", TextCleaner.clean("Andiamo al mare sabato. No. Domenica."))
        assertEquals("Andiamo al mare domenica, però controllo il meteo.", TextCleaner.clean("Andiamo al mare sabato, no, domenica, però controllo il meteo."))
        assertEquals("Andiamo al mare lunedì.", TextCleaner.clean("Andiamo al mare sabato, no, domenica, no, lunedì."))
    }

    @Test
    fun timePhrasesWithModifiers() {
        assertEquals("Andiamo al mare domenica prossima.", TextCleaner.clean("Andiamo al mare sabato prossimo, no, domenica."))
        assertEquals("Andiamo al mare domenica prossima.", TextCleaner.clean("Andiamo al mare sabato prossimo, no, domenica prossima."))
        assertEquals("Ci vediamo lunedì prossimo.", TextCleaner.clean("Ci vediamo domenica prossima, no, lunedì."))
        assertEquals("Ci vediamo sabato scorso.", TextCleaner.clean("Ci vediamo venerdì scorso, anzi sabato."))
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado a Roma, o meglio a Milano."))
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado a Roma, meglio a Milano."))
        assertEquals("Mi piacerebbe molto andare al mare questa domenica.", TextCleaner.clean("Mi piacerebbe molto andare al mare questo sabato, anzi no scusa questa domenica."))
        assertEquals("Andiamo la domenica prossima.", TextCleaner.clean("Andiamo il sabato prossimo, no, domenica."))
        assertEquals("Andiamo la domenica prossima.", TextCleaner.clean("Andiamo il sabato prossimo, no, domenica prossima."))
        assertEquals("La settimana prossima.", TextCleaner.clean("Il mese prossimo, no, la settimana prossima."))
        assertEquals("La settimana prossima.", TextCleaner.clean("Il mese prossimo, no, settimana."))
        assertEquals("Ci vediamo sabato prossimo.", TextCleaner.clean("Ci vediamo venerdì prossimo, no, sabato."))
    }

    @Test
    fun moreNaturalMarkers() {
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, ops, domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, oops, domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, meglio domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, o meglio domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, intendo domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, intendo dire domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, mi sono sbagliato, domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, ho sbagliato, domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, cioè no, domenica."))
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo sabato, ah no, domenica."))
    }

    @Test
    fun combinedArticlesPrepositionsAndGender() {
        assertEquals("Prendi il pane.", TextCleaner.clean("Prendi il latte, no, il pane."))
        assertEquals("Ci vediamo alle quattro.", TextCleaner.clean("Ci vediamo alle tre, no, alle quattro."))
        assertEquals("Ci vediamo alle quattro.", TextCleaner.clean("Ci vediamo alle tre, no, quattro."))
        assertEquals("Ci vediamo le quattro.", TextCleaner.clean("Ci vediamo alle tre, no, le quattro."))
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado a Roma, no, a Milano."))
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado a Roma, no, Milano."))
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado non a Roma, anzi a Milano."))
        assertEquals("A Milano.", TextCleaner.clean("Non a Roma, anzi a Milano."))
        assertEquals("Domenica.", TextCleaner.clean("Non sabato, anzi domenica."))
        assertEquals("Andiamo la domenica.", TextCleaner.clean("Andiamo il sabato, no, domenica."))
        assertEquals("Andiamo il sabato.", TextCleaner.clean("Andiamo la domenica, no, sabato."))
        assertEquals("Andiamo quest'estate.", TextCleaner.clean("Andiamo quest'anno, no, estate."))
        assertEquals("Andiamo in vacanza quest'estate.", TextCleaner.clean("Andiamo in vacanza questo inverno, anzi estate."))
        assertEquals("Prendi la riunione.", TextCleaner.clean("Prendi l'appuntamento, no, riunione."))
        assertEquals("Prendi l'appuntamento.", TextCleaner.clean("Prendi la riunione, no, appuntamento."))
        assertEquals("Vado all'appuntamento.", TextCleaner.clean("Vado questo sabato, no, all'appuntamento."))
    }

    @Test
    fun contrastNonMa() {
        assertEquals("Andiamo domenica.", TextCleaner.clean("Andiamo non sabato, ma domenica."))
        assertEquals("Domenica.", TextCleaner.clean("Non sabato, ma domenica."))
        assertEquals("Vado a Milano.", TextCleaner.clean("Vado non a Roma, ma a Milano."))
        assertEquals("Prendi il pane.", TextCleaner.clean("Prendi non il latte, ma il pane."))
        assertEquals("Domani.", TextCleaner.clean("Non oggi, ma domani."))
        assertEquals("Ci vediamo alle quattro.", TextCleaner.clean("Ci vediamo non alle tre, ma alle quattro."))
        assertEquals("La montagna.", TextCleaner.clean("Non il mare, bensì la montagna."))
        assertEquals("Domani.", TextCleaner.clean("Non oggi, piuttosto domani."))
        assertEquals("Domenica.", TextCleaner.clean("Non sabato, invece domenica."))
        assertEquals("Preferisco la montagna.", TextCleaner.clean("Preferisco non il mare, ma la montagna."))
        assertEquals("Preferisco lo studio.", TextCleaner.clean("Preferisco non il lavoro, ma lo studio."))
        assertEquals("Preferisco il lavoro.", TextCleaner.clean("Preferisco non lo studio, ma il lavoro."))
        assertEquals("Costa venti euro.", TextCleaner.clean("Costa dieci euro, anzi venti."))
        assertEquals("Costa quindici euro.", TextCleaner.clean("Costa dieci euro, no, quindici."))
    }

    @Test
    fun normalSpeechIsNotDamaged() {
        assertEquals("Dimmi cosa pensi.", TextCleaner.clean("Dimmi cosa pensi."))
        assertEquals("Non intendo venire.", TextCleaner.clean("Non intendo venire."))
        assertEquals("Non aspetta nessuno.", TextCleaner.clean("Non aspetta nessuno."))
        assertEquals("Aspetta un attimo, vado.", TextCleaner.clean("Aspetta un attimo, vado."))
        assertEquals("Non capisco, cosa vuoi?", TextCleaner.clean("Non capisco, cosa vuoi?"))
        assertEquals("Se piove, cosa facciamo?", TextCleaner.clean("Se piove, cosa facciamo?"))
        assertEquals("Gli studenti, cosa fanno?", TextCleaner.clean("Gli studenti, cosa fanno?"))
        assertEquals("Vuoi venire o no?", TextCleaner.clean("Vuoi venire o no?"))
        assertEquals("Viene o no domani?", TextCleaner.clean("Viene o no domani?"))
        assertEquals("Non lo so, scusa, puoi ripetere?", TextCleaner.clean("Non lo so, scusa, puoi ripetere?"))
        assertEquals("Non mi piace, anzi lo odio.", TextCleaner.clean("Non mi piace, anzi lo odio."))
        assertEquals("Mi piace, no, lo adoro.", TextCleaner.clean("Mi piace, no, lo adoro."))
        assertEquals("Non è bello, anzi bruttissimo.", TextCleaner.clean("Non è bello, anzi bruttissimo."))
        assertEquals("Il libro è bello, anzi il film è bello.", TextCleaner.clean("Il libro è bello, anzi il film è bello."))
        assertEquals("Andiamo sabato, no, grazie.", TextCleaner.clean("Andiamo sabato, no, grazie."))
        assertEquals("Andiamo sabato, no, non so.", TextCleaner.clean("Andiamo sabato, no, non so."))
        assertEquals("Andiamo sabato, no, davvero.", TextCleaner.clean("Andiamo sabato, no, davvero."))
        assertEquals("Andiamo sabato, no, per me.", TextCleaner.clean("Andiamo sabato, no, per me."))
        assertEquals("Non lo so, ma forse vengo.", TextCleaner.clean("Non lo so, ma forse vengo."))
        assertEquals("Non mi piace il mare, ma la montagna.", TextCleaner.clean("Non mi piace il mare, ma la montagna."))
        assertEquals("Non solo il mare, ma anche la montagna.", TextCleaner.clean("Non solo il mare, ma anche la montagna."))
        assertEquals("Non compra il pane, ma il latte.", TextCleaner.clean("Non compra il pane, ma il latte."))
        assertEquals("Non lavoro, ma studio.", TextCleaner.clean("Non lavoro, ma studio."))
        assertEquals("Non voglio il tè, ma il caffè.", TextCleaner.clean("Non voglio il tè, ma il caffè."))
        assertEquals("Non è bello, ma bellissimo.", TextCleaner.clean("Non è bello, ma bellissimo."))
        assertEquals("Prendi il latte, non il pane.", TextCleaner.clean("Prendi il latte, non il pane."))
        assertEquals("Vado a Milano e poi torno.", TextCleaner.clean("Vado a Roma, anzi a Milano e poi torno."))
        assertEquals("È bellissimo.", TextCleaner.clean("È bello, anzi bellissimo."))
    }

    @Test
    fun voicePunctuationCommands() {
        assertEquals(
            "Ciao, come stai?",
            TextCleaner.clean("Ciao virgola come stai punto interrogativo", punctuation = true, dictionary = emptyList()),
        )
        assertEquals(
            "Ciao, come stai.",
            TextCleaner.clean("Ciao virgola come stai punto", punctuation = true, dictionary = emptyList()),
        )
        assertEquals(
            "Attenzione! Prima riga.\nSeconda riga: ecco fatto.",
            TextCleaner.clean(
                "Attenzione punto esclamativo prima riga punto e a capo seconda riga due punti ecco fatto punto",
                punctuation = true,
                dictionary = emptyList(),
            ),
        )
        assertEquals(
            "Prima parte; seconda parte.",
            TextCleaner.clean("Prima parte punto e virgola seconda parte punto", punctuation = true, dictionary = emptyList()),
        )
        assertEquals(
            "Prima riga\nSeconda riga",
            TextCleaner.clean("Prima riga a capo seconda riga", punctuation = true, dictionary = emptyList()),
        )
        // Senza l'opzione i comandi restano parole.
        assertEquals("Ciao virgola come stai", TextCleaner.clean("Ciao virgola come stai"))
        // Con "Ripulisci il testo" spento la punteggiatura vocale funziona da sola.
        assertEquals("Ciao, come stai?", TextCleaner.punctuate("Ciao virgola come stai punto interrogativo", emptyList()))
    }

    @Test
    fun voicePunctuationKeepsCommonNouns() {
        assertEquals("Questo è il punto", TextCleaner.clean("Questo è il punto", punctuation = true, dictionary = emptyList()))
        assertEquals("Ho un punto debole", TextCleaner.clean("Ho un punto debole", punctuation = true, dictionary = emptyList()))
        assertEquals("Il punto di vista è mio", TextCleaner.clean("Il punto di vista è mio", punctuation = true, dictionary = emptyList()))
        assertEquals("Metti una virgola qui", TextCleaner.clean("Metti una virgola qui", punctuation = true, dictionary = emptyList()))
        assertEquals("La virgola è importante", TextCleaner.clean("La virgola è importante", punctuation = true, dictionary = emptyList()))
        assertEquals("Questo è il punto.", TextCleaner.clean("Questo è il punto.", punctuation = true, dictionary = emptyList()))
    }

    @Test
    fun personalDictionaryIsProtected() {
        assertEquals(
            "Vado a trovare Marco.",
            TextCleaner.clean("Ehm, vado a trovare marco.", punctuation = false, dictionary = listOf("Marco")),
        )
        assertEquals(
            "Ciao, Marco, come stai?",
            TextCleaner.clean(
                "Ciao virgola marco virgola come stai punto interrogativo",
                punctuation = true,
                dictionary = listOf("Marco"),
            ),
        )
        assertEquals(
            "Uso GitHub ogni giorno.",
            TextCleaner.clean("Uso github ogni giorno.", punctuation = false, dictionary = listOf("GitHub")),
        )
        assertEquals(
            "Ciao, Marco.",
            TextCleaner.punctuate("Ciao virgola marco punto", listOf("Marco")),
        )
        // Una voce del dizionario non viene toccata nemmeno dalla punteggiatura vocale.
        assertEquals(
            "Il mio Punto è questo Punto",
            TextCleaner.clean("Il mio punto è questo punto", punctuation = true, dictionary = listOf("Punto")),
        )
    }

    @Test
    fun versionComparison() {
        assertTrue(UpdateManager.isNewer("0.2.0", "0.1.1"))
        assertTrue(UpdateManager.isNewer("v0.2.10", "0.2.9"))
        assertTrue(UpdateManager.isNewer("1.0", "0.9.9"))
        assertFalse(UpdateManager.isNewer("0.2.0", "0.2.0"))
        assertFalse(UpdateManager.isNewer("0.1.9", "0.2.0"))
    }
}
