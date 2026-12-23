package com.detta.app.asr

import java.util.Locale

/**
 * Pulizia leggera della trascrizione (pensata per l'italiano):
 *  - toglie le interiezioni riempitivo ("ehm", "uhm", ...);
 *  - toglie i riempitivi isolati tra virgole ("praticamente, ...", "..., cioè, ...");
 *  - risolve le autocorrezioni ("sabato, scusa no domenica" -> "domenica");
 *  - elimina le ripetizioni da balbettio ("ieri ieri ieri" -> "ieri");
 *  - sistema spazi, punteggiatura e maiuscole a inizio frase.
 * Se qualcosa va storto restituisce il testo solo normalizzato negli spazi.
 */
object TextCleaner {

    private val MULTI_SPACE = Regex("\\s+")

    private val FILLER = Regex(
        "(?i)\\b(?:uhhh|uhh|uhm|umm|ehm|ehh|ahm|hmm|mmm|mm|mhm|uh|um|hm|mh|em|eh|ah|oh|boh|mah|beh|bè)\\b[,.!?]?",
    )

    // Riempitivi che togliamo solo quando sono isolati tra virgole o a inizio frase.
    private val DISCOURSE_FILLER = Regex(
        "(?i)(^|,\\s*)(?:cioè|cioe|praticamente|insomma|diciamo|tipo|come dire|in pratica|per così dire)\\s*,\\s*",
    )

    // Spazi "strani" che alcuni modelli inseriscono (spazio unificatore, fine, sottile).
    private val ODD_SPACES = Regex("[\\u00A0\\u2007\\u202F\\u2009\\u200A]")

    // Separatori accettati dentro e attorno a un marcatore di autocorrezione.
    private const val SEP_CLASS = "[\\s,.;:!?…–—-]"

    // Un "atomo" del marcatore: una parola o formula che segnala un'autocorrezione.
    // "scusa" viene a volte trascritto male dai modelli ("cusa", "cosa", "chiusa").
    private const val ATOM_PATTERN =
        "(?:mi\\s+sono\\s+spiegato\\s+male|mi\\s+sono\\s+sbagliato|ho\\s+sbagliato|mi\\s+sbagliavo" +
            "|mi\\s+correggo|correggo" +
            "|intendo\\s+dire|intendo|intendevo\\s+dire|intendevo|volevo\\s+dire" +
            "|scusate(?:mi)?|scusami|scusa(?:mi|te)?|scusi" +
            "|perdonatemi|perdonami|perdonate|perdona(?:mi|te)?|perdoni|perdono|pardon" +
            "|aspetta|aspè" +
            "|un\\s+(?:attimo|secondo|momento)" +
            "|ops|oops|opss" +
            "|o\\s+meglio|meglio|anzi" +
            "|cioè\\s+no|cioe\\s+no" +
            "|cusa|cosa|chiusa|no)(?![\\p{L}])"

    private val ATOM = Regex("(?i)$ATOM_PATTERN")

    // Un marcatore può essere una sequenza: "anzi no scusa", "no, aspetta, no", "scusa, no, aspetta"...
    private const val ATOM_SEQ = "$ATOM_PATTERN(?:$SEP_CLASS+$ATOM_PATTERN)*"

    // Gruppi: 1 = separatore prima del marcatore, 2 = marcatore, 3 = separatori dopo il marcatore.
    private val REPAIR = Regex("(?i)([,;:]\\s*|\\s+)($ATOM_SEQ)($SEP_CLASS*)")

    // "non X, ma Y" / "non X, bensì Y" / "non X, invece Y" / "non X, piuttosto Y".
    private val CONTRAST = Regex(
        "(?i)(?<![\\p{L}\\p{N}])non\\s+([\\p{L}\\p{N}][\\p{L}\\p{N}'’]*(?:\\s+[\\p{L}\\p{N}][\\p{L}\\p{N}'’]*){0,3})" +
            "(?:\\s*,\\s*|\\s+)(?:ma|bensì|bensi|invece|piuttosto)(?![\\p{L}])(?:\\s*,\\s*|\\s+)",
    )

    private val TAIL_WORD = Regex("(\\p{L}[\\p{L}'’]*)[\\s,.;:!?…–—-]*$")
    private val SECOND_WORD = Regex("(\\p{L}[\\p{L}'’]*)([ \\t]*)$")
    private val HEAD_WORD = Regex("^\\s*(\\p{L}[\\p{L}'’]*)")
    private val WORD_TOKEN = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’]*")
    private val ELIDED_TOKEN = Regex("(?i)^(l|all|dall|dell|nell|sull|coll|quest|quell|un)['’]([\\p{L}].*)$")
    private val NON_BEFORE = Regex("(?i)(?<![\\p{L}])non[ \\t]+$")

    private val PREPOSITIONS = setOf(
        "a", "al", "allo", "alla", "ai", "agli", "alle",
        "da", "dal", "dallo", "dalla", "dai", "dagli", "dalle",
        "di", "del", "dello", "della", "dei", "degli", "delle",
        "in", "nel", "nello", "nella", "nei", "negli", "nelle",
        "su", "sul", "sullo", "sulla", "sui", "sugli", "sulle",
        "con", "col", "coi", "per", "tra", "fra", "senza", "verso", "entro", "oltre", "fino", "durante",
        "contro", "sopra", "sotto", "dentro", "fuori", "dopo", "prima",
    )
    private val ARTICLES = setOf("il", "lo", "la", "i", "gli", "le", "l", "un", "uno", "una")
    private val DEMONSTRATIVES = setOf(
        "questo", "questa", "questi", "queste", "quel", "quello", "quella", "quei", "quegli", "quelle",
        "sto", "sta", "sti", "ste",
    )
    private val POSSESSIVES = setOf(
        "mio", "mia", "miei", "mie", "tuo", "tua", "tuoi", "tue", "suo", "sua", "suoi", "sue",
        "nostro", "nostra", "nostri", "nostre", "vostro", "vostra", "vostri", "vostre", "loro",
    )
    private val COMBINABLE = PREPOSITIONS + ARTICLES + DEMONSTRATIVES + POSSESSIVES
    private val ELIDED_COMBINABLE = setOf("l", "all", "dall", "dell", "nell", "sull", "coll", "quest", "quell", "un")

    private val NUMBERS = setOf(
        "zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci",
        "undici", "dodici", "tredici", "quattordici", "quindici", "sedici", "diciassette", "diciotto", "diciannove",
        "venti", "ventuno", "ventidue", "ventitré", "ventitre", "ventiquattro", "venticinque", "ventisei",
        "ventisette", "ventotto", "ventinove", "trenta", "quaranta", "cinquanta", "sessanta", "settanta",
        "ottanta", "novanta", "cento", "mille",
    )
    private val TIME_WORDS = setOf(
        "oggi", "domani", "ieri", "dopodomani", "stasera", "stamattina", "stanotte", "adesso", "ora", "subito",
        "prima", "dopo", "qui", "qua", "lì", "là",
    )
    private val DAYS = setOf("lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato", "domenica")
    private val TIME_NOUNS = DAYS + setOf("mese", "settimana", "anno", "weekend")
    private val TIME_MODIFIERS = setOf("prossimo", "prossima", "scorso", "scorsa")
    private val X_STARTERS = COMBINABLE + NUMBERS + TIME_WORDS +
        setOf("ogni", "qualche", "altro", "altra", "altri", "altre", "certo", "certa")

    private val SOFT_ATOMS = setOf("anzi", "o meglio", "meglio")
    private val COMMA_REQUIRED = setOf(
        "intendo", "intendo dire", "intendevo", "intendevo dire", "volevo dire", "mi correggo", "correggo",
        "aspetta", "aspè", "perdona", "perdoni", "perdonate", "perdono", "perdonami", "perdonatemi",
        "meglio", "cusa", "cosa", "chiusa", "mi sono sbagliato", "mi sono spiegato male", "ho sbagliato",
        "mi sbagliavo", "un attimo", "un secondo", "un momento",
    )
    private val PREV_BEFORE_CAREFUL = setOf("no", "scusa", "scusi", "scusami", "scusate", "aspetta", "ops", "anzi")

    private val FIRST_BAD = setOf(
        "non", "ma", "e", "ed", "o", "od", "oppure", "né", "ne", "sia", "però", "pero", "quindi", "allora",
        "comunque", "invece", "grazie", "prego", "figurati", "davvero", "assolutamente", "affatto", "d'accordo",
        "niente", "nulla", "mai", "così", "cosi", "solo", "anche", "proprio", "cosa", "come", "chi", "dove",
        "quando", "quanto", "quanta", "quanti", "quante", "quale", "quali", "perché", "perche", "se", "che",
        "forse", "magari", "quasi", "certo", "sicuro", "ok", "okay", "bene", "va", "sì",
    )
    private val INNER_BAD = setOf(
        "non", "ma", "che", "se", "perché", "perche", "come", "cosa", "chi", "dove", "quando", "quanto", "quanta",
        "quanti", "quante", "quale", "quali", "però", "pero", "quindi", "allora", "comunque", "grazie", "prego",
        "figurati", "davvero", "assolutamente", "affatto", "d'accordo", "niente", "nulla", "mai", "solo", "anche",
        "invece", "proprio", "forse", "magari", "quasi", "certo", "sicuro", "ok", "okay", "bene", "sì", "va",
        "così", "cosi", "ancora",
    )
    private val BAD_PHRASES = setOf(
        "per me", "per ora", "per niente", "per carità", "per favore", "per adesso", "per esempio", "per fortuna",
        "per caso", "tra l'altro", "in effetti", "a proposito", "più o meno", "piuttosto che", "un attimo",
        "un secondo", "un momento", "lo so", "non so", "mi sa", "mi dispiace", "mi piace", "ti va", "va bene",
        "ma anche",
    )
    private val NO_PREV_BAD = setOf("o", "od", "oppure", "se", "ma", "e", "ed", "che", "non", "né", "ne", "sia", "quando", "come", "cosa")
    private val CLITICS = setOf("lo", "la", "li", "le", "mi", "ti", "si", "ci", "vi", "ne")
    private val X_BAD = setOf(
        "non", "ma", "che", "se", "perché", "perche", "come", "cosa", "chi", "dove", "quando", "quanto", "quanta",
        "quanti", "quante", "quale", "quali", "proprio", "tutto", "tutta", "tutti", "tutte", "niente", "nulla",
        "sempre", "mai", "anche", "solo", "più", "piu", "meno", "forse", "quasi", "sì", "no", "ok", "bene",
        "grazie", "davvero", "assolutamente", "affatto", "quindi", "allora", "comunque", "però", "pero", "invece",
    )
    private val Y_BAD = setOf("anche", "neanche", "nemmeno", "non", "solo", "però", "pero", "quindi", "allora", "comunque", "che", "più", "piu", "meno", "neppure", "manco")

    // Verbi comuni (forme coniugate e infinitive) usati per capire se dopo il marcatore inizia una frase
    // invece di una parola/frase che sostituisce quella sbagliata.
    private val VERBS = setOf(
        "è", "e'", "sono", "sei", "siamo", "siete", "ero", "eri", "era", "eravamo", "eravate", "erano",
        "sarò", "sarai", "sarà", "saremo", "sarete", "saranno", "sarei", "saresti", "sarebbe", "saremmo", "sarebbero",
        "ho", "hai", "ha", "abbiamo", "avete", "hanno", "avevo", "avevi", "aveva", "avevamo", "avevate", "avevano",
        "avrò", "avrai", "avrà", "avremo", "avrete", "avranno", "avrei", "avresti", "avrebbe", "avrebbero",
        "so", "sai", "sa", "sappiamo", "sapete", "sanno", "sapevo", "sapevi", "sapeva", "sapevano",
        "voglio", "vuoi", "vuole", "vogliamo", "volete", "vogliono", "volevo", "volevi", "voleva", "volevano",
        "vorrei", "vorresti", "vorrebbe", "vorremmo", "vorreste", "vorrebbero",
        "posso", "puoi", "può", "possiamo", "potete", "possono", "potevo", "potevi", "poteva", "potevano",
        "potrei", "potresti", "potrebbe", "potremmo", "potreste", "potrebbero",
        "devo", "devi", "deve", "dobbiamo", "dovete", "devono", "dovevo", "dovevi", "doveva", "dovevano",
        "dovrei", "dovresti", "dovrebbe", "dovremmo", "dovreste", "dovrebbero",
        "faccio", "fai", "fa", "facciamo", "fate", "fanno", "facevo", "facevi", "faceva", "facevano",
        "farò", "farai", "farà", "faremo", "farete", "faranno", "farei", "faresti", "farebbe",
        "dico", "dici", "dice", "diciamo", "dite", "dicono", "dicevo", "dicevi", "diceva", "dicevano",
        "dirò", "dirai", "dirà", "diremo", "direte", "diranno", "direi", "diresti", "direbbe",
        "penso", "pensi", "pensa", "pensiamo", "pensate", "pensano", "pensavo", "pensavi", "pensava",
        "credo", "credi", "crede", "crediamo", "credete", "credono", "credevo", "credevi", "credeva",
        "vedo", "vedi", "vede", "vediamo", "vedete", "vedono", "vedevo", "vedevi", "vedeva",
        "sento", "senti", "sente", "sentiamo", "sentite", "sentono", "sentivo", "sentivi", "sentiva",
        "capisco", "capisci", "capisce", "capiamo", "capite", "capiscono", "capivo", "capivi", "capiva",
        "parlo", "parli", "parla", "parliamo", "parlate", "parlano", "parlavo", "parlavi", "parlava",
        "chiamo", "chiami", "chiama", "chiamiamo", "chiamate", "chiamano",
        "guardo", "guardi", "guarda", "guardiamo", "guardate", "guardano",
        "ascolto", "ascolti", "ascolta", "ascoltiamo", "ascoltate", "ascoltano",
        "aspetto", "aspetti", "aspetta", "aspettiamo", "aspettate", "aspettano",
        "cerco", "cerchi", "cerca", "cerchiamo", "cercate", "cercano",
        "trovo", "trovi", "trova", "troviamo", "trovate", "trovano",
        "prendo", "prendi", "prende", "prendiamo", "prendete", "prendono", "prendevo", "prendeva",
        "metto", "metti", "mette", "mettiamo", "mettete", "mettono",
        "porto", "porti", "porta", "portiamo", "portate", "portano",
        "lascio", "lasci", "lascia", "lasciamo", "lasciate", "lasciano",
        "tengo", "tieni", "tiene", "teniamo", "tenete", "tengono",
        "mangio", "mangi", "mangia", "mangiamo", "mangiate", "mangiano",
        "bevo", "bevi", "beve", "beviamo", "bevete", "bevono",
        "dormo", "dormi", "dorme", "dormiamo", "dormite", "dormono",
        "gioco", "giochi", "gioca", "giochiamo", "giocate", "giocano",
        "lavoro", "lavori", "lavora", "lavoriamo", "lavorate", "lavorano",
        "abito", "abiti", "abita", "abitiamo", "abitate", "abitano",
        "arrivo", "arrivi", "arriva", "arriviamo", "arrivate", "arrivano",
        "torno", "torni", "torna", "torniamo", "tornate", "tornano",
        "resto", "resti", "resta", "restiamo", "restate", "restano",
        "rimango", "rimani", "rimane", "rimaniamo", "rimanete", "rimangono",
        "sto", "stai", "sta", "stiamo", "state", "stanno", "stavo", "stavi", "stava", "stavamo", "stavano",
        "vado", "vai", "va", "andiamo", "andate", "vanno", "andavo", "andavi", "andava", "andavano",
        "andrò", "andrai", "andrà", "andremo", "andrete", "andranno", "andrei", "andresti", "andrebbe",
        "vengo", "vieni", "viene", "veniamo", "venite", "vengono", "venivo", "venivi", "veniva", "venivano",
        "verrò", "verrai", "verrà", "verremo", "verrete", "verranno", "verrei", "verresti", "verrebbe",
        "parto", "parti", "parte", "partiamo", "partite", "partono",
        "finisco", "finisci", "finisce", "finiamo", "finite", "finiscono",
        "comincio", "cominci", "comincia", "cominciamo", "cominciate", "cominciano",
        "inizio", "inizi", "inizia", "iniziamo", "iniziate", "iniziano",
        "provo", "provi", "prova", "proviamo", "provate", "provano",
        "pago", "paghi", "paga", "paghiamo", "pagate", "pagano",
        "spendo", "spendi", "spende", "spendiamo", "spendete", "spendono",
        "vendo", "vendi", "vende", "vendiamo", "vendete", "vendono",
        "compro", "compra", "compriamo", "comprate", "comprano",
        "aiuto", "aiuti", "aiuta", "aiutiamo", "aiutate", "aiutano",
        "ricordo", "ricordi", "ricorda", "ricordiamo", "ricordate", "ricordano",
        "odio", "odi", "odia", "odiamo", "odiate", "odiano",
        "amo", "ami", "ama", "amiamo", "amate", "amano",
        "piace", "piacciono", "dispiace", "piaci", "piacerebbe", "piacerebbero",
        "pare", "sembra", "sembrano", "sembrava",
        "basta", "bastano", "serve", "servono", "manca", "mancano", "costa", "costano", "vale", "valgono",
        "succede", "succedono", "succederà", "succedeva",
        "intendo", "intendi", "intende", "intendiamo", "intendete", "intendono", "intendevo", "intendevi", "intendeva",
        "conosco", "conosci", "conosce", "conosciamo", "conoscete", "conoscono",
        "dimentico", "dimentichi", "dimentica", "dimenticavo",
        "dimmi", "ripeto", "ripeti", "ripete", "ripetono", "ripetere",
        "preferisco", "preferisci", "preferisce", "preferiamo", "preferite", "preferiscono",
        "studio", "studi", "studia", "studiamo", "studiate", "studiano",
        "suona", "suoniamo", "suonate", "suonano",
        "canta", "cantiamo", "cantate", "cantano",
        "balla", "balliamo", "ballate", "ballano",
        "corro", "corri", "corre", "corriamo", "correte", "corrono",
        "leggo", "leggi", "legge", "leggiamo", "leggete", "leggono",
        "scrivo", "scrivi", "scrive", "scriviamo", "scrivete", "scrivono",
        "apro", "apri", "apre", "apriamo", "aprite", "aprono",
        "chiudo", "chiudi", "chiude", "chiudiamo", "chiudete", "chiudono",
        "scelgo", "scegli", "sceglie", "scegliamo", "scegliete", "scelgono",
        "adoro", "adori", "adora", "adoriamo", "adorate", "adorano",
        "spero", "speri", "spera", "speriamo", "sperate", "sperano", "speravo", "sperava",
        "immagino", "immagini", "immagina", "immaginiamo", "immaginate", "immaginano", "immaginavo", "immaginava",
        "consiglio", "consigli", "consiglia", "consigliamo", "consigliate", "consigliano",
        "ritengo", "ritieni", "ritiene", "riteniamo", "ritenete", "ritengono", "ritenevo", "riteneva",
        "temo", "temi", "teme", "temiamo", "temete", "temono", "temevo", "temevi", "temevano",
        "considero", "consideri", "considera", "consideriamo", "considerate", "considerano", "consideravo",
        "occorre", "bisogna",
        "telefono", "telefoni", "telefona", "telefoniamo", "telefonate", "telefonano",
        "c'è", "c’è", "c'era", "c’era", "c'erano", "c’erano",
        "andando", "facendo", "vedendo", "dicendo", "pensando", "parlando", "mangiando", "studiando",
        "lavorando", "giocando", "dormendo", "correndo", "leggendo", "scrivendo", "prendendo", "aspettando",
        "cercando", "trovando", "portando", "lasciando", "tenendo", "venendo", "partendo", "tornando",
        "arrivando", "essendo", "avendo", "volendo", "potendo", "dovendo", "sapendo",
    )
    private val AMBIGUOUS_VERBS = setOf(
        "lavoro", "lavori", "studio", "studi", "gioco", "giochi", "aiuto", "aiuti", "odio", "credo",
        "porto", "porti", "porta", "prova", "paga", "resta", "costa", "passo", "passi", "arrivo", "arrivi",
        "parto", "parti", "resto", "aspetto", "aspetti", "amo", "cerca", "telefono", "telefoni",
    )
    private val PURE_VERBS = VERBS - AMBIGUOUS_VERBS

    private val ELIDABLE = mapOf(
        "il" to "l'", "la" to "l'", "lo" to "l'", "una" to "un'",
        "questo" to "quest'", "questa" to "quest'", "quello" to "quell'", "quella" to "quell'",
    )
    private val TO_FEM = mapOf(
        "questo" to "questa", "sto" to "sta", "quel" to "quella", "quello" to "quella",
        "il" to "la", "lo" to "la", "un" to "una", "uno" to "una",
        "mio" to "mia", "tuo" to "tua", "suo" to "sua", "nostro" to "nostra", "vostro" to "vostra",
        "i" to "le", "gli" to "le", "quei" to "quelle", "quegli" to "quelle", "questi" to "queste",
    )
    private val TO_MASC = mapOf(
        "questa" to "questo", "sta" to "sto", "quella" to "quel",
        "la" to "il", "una" to "un", "mia" to "mio", "tua" to "tuo", "sua" to "suo",
        "nostra" to "nostro", "vostra" to "vostro", "le" to "i", "queste" to "questi", "quelle" to "quei",
    )
    private val FEMININE = setOf(
        "notte", "call", "mail", "email", "chat", "app", "estate", "primavera", "chiave", "classe", "frase",
        "torre", "sede", "mattina", "sera", "domenica", "settimana", "ora", "volta", "cena", "pausa", "vacanza",
        "partenza", "partita", "intervista", "terapia", "palestra", "festa", "stazione", "riunione", "lezione",
    )
    private val MASC_A_EXCEPTIONS = setOf(
        "problema", "problemi", "tema", "temi", "sistema", "sistemi", "programma", "programmi", "clima",
        "panorama", "diploma", "telegramma", "poema", "dilemma", "fantasma", "schema", "schemi", "enigma",
        "dogma", "lemma", "stigma", "aroma", "cinema", "profeta", "poeta", "atleta", "pianeta", "papà", "scià",
    )

    private val PUNCT_BEFORE_PROTECTED = ARTICLES + PREPOSITIONS + DEMONSTRATIVES + POSSESSIVES + setOf(
        "primo", "secondo", "terzo", "quarto", "ultimo", "altro", "altra", "ogni", "nessun", "nessuno",
        "alcun", "alcuna", "certo", "certa", "tale", "che", "prossimo", "prossima",
    )
    // Comandi vocali di punteggiatura, dal più lungo al più corto.
    private val PUNCT_COMMANDS = listOf(
        "punto e a capo" to ".\n",
        "punto e virgola" to ";",
        "punto interrogativo" to "?",
        "punto esclamativo" to "!",
        "due punti" to ":",
        "a capo" to "\n",
        "virgola" to ",",
        "punto" to ".",
    )
    // Parole che dopo "punto" o "virgola" indicano il nome comune ("un punto debole", "virgola mobile").
    private val PUNTO_NEXT_PROTECTED = setOf(
        "di", "del", "dello", "della", "dei", "degli", "delle", "da", "dal", "dallo", "dalla", "dai", "dagli", "dalle",
        "in", "nel", "nello", "nella", "nei", "negli", "nelle", "a", "al", "allo", "alla", "ai", "agli", "alle",
        "su", "sul", "sullo", "sulla", "sui", "sugli", "sulle", "per", "con", "col", "coi", "tra", "fra",
        "primo", "secondo", "terzo", "quarto", "ultimo", "cardinale", "cardinali", "debole", "forte", "fermo",
        "forza", "appoggio", "riferimento", "incontro", "contatto", "vendita", "nascita", "partenza",
    )
    private val VIRGOLA_NEXT_PROTECTED = setOf("mobile", "fissa", "decimale", "in", "di")
    private val PREV_WORD = Regex("([\\p{L}][\\p{L}'’]*)\\s*[,.;:!?…]*\\s*$")
    private val NEXT_WORD = Regex("^\\s*([\\p{L}][\\p{L}'’]*)")
    private const val DICT_TOKEN_PREFIX = "Zqx"
    private const val DICT_TOKEN_SUFFIX = "z"

    /** Pulizia classica (senza punteggiatura vocale né dizionario). */
    fun clean(raw: String): String = clean(raw, punctuation = false, dictionary = emptyList())

    /**
     * Pulizia completa. Con [punctuation] i comandi dettati ("virgola", "punto", "a capo"...)
     * diventano segni di punteggiatura. Con [dictionary] le parole e i nomi elencati restano
     * come scritti dall'utente e non vengono modificati dal resto della pulizia.
     */
    fun clean(raw: String, punctuation: Boolean, dictionary: List<String>): String {
        val base = raw.replace(ODD_SPACES, " ").replace(MULTI_SPACE, " ").trim()
        if (base.isEmpty()) return ""
        return try {
            val (masked, saved) = protectDictionary(base, dictionary)
            var text = if (punctuation) applyVoicePunctuation(masked) else masked
            text = FILLER.replace(text, " ")
            text = DISCOURSE_FILLER.replace(text) { m -> if (m.groupValues[1].startsWith(",")) "," else "" }
            text = applyRewrites(text)
            text = collapseStutters(text)
            text = normalizePunctuation(text)
            restoreDictionary(text, saved)
        } catch (_: Throwable) {
            base
        }
    }

    /** Solo punteggiatura vocale e normalizzazione (usata quando "Ripulisci il testo" è spento). */
    fun punctuate(raw: String, dictionary: List<String>): String {
        val base = raw.replace(ODD_SPACES, " ").replace(MULTI_SPACE, " ").trim()
        if (base.isEmpty()) return ""
        return try {
            val (masked, saved) = protectDictionary(base, dictionary)
            val text = normalizePunctuation(applyVoicePunctuation(masked))
            restoreDictionary(text, saved)
        } catch (_: Throwable) {
            base
        }
    }

    private fun applyVoicePunctuation(input: String): String {
        var text = input
        for ((phrase, symbol) in PUNCT_COMMANDS) {
            val pattern = phrase.split(' ').joinToString("\\s+") { Regex.escape(it) }
            val regex = Regex("(?i)(?<![\\p{L}])(?:$pattern)(?![\\p{L}])[ \\t]*[.,;:!?…]?")
            text = regex.replace(text) { m ->
                val before = text.substring(0, m.range.first)
                val prev = PREV_WORD.find(before)?.groupValues?.get(1)?.lowercase(Locale.ITALIAN)
                if (prev != null && prev in PUNCT_BEFORE_PROTECTED) return@replace m.value
                val after = text.substring(m.range.last + 1)
                val next = NEXT_WORD.find(after)?.groupValues?.get(1)?.lowercase(Locale.ITALIAN)
                if (phrase == "punto" && next != null && next in PUNTO_NEXT_PROTECTED) return@replace m.value
                if (phrase == "virgola" && next != null && next in VIRGOLA_NEXT_PROTECTED) return@replace m.value
                symbol
            }
        }
        return text
    }

    private fun tokenFor(index: Int): String {
        val letters = index.toString().map { 'a' + (it - '0') }.joinToString("")
        return DICT_TOKEN_PREFIX + letters + DICT_TOKEN_SUFFIX
    }

    /**
     * Sostituisce temporaneamente le voci del dizionario con segnaposto di sole lettere:
     * la pulizia li tratta come parole normali ma non li modifica.
     */
    private fun protectDictionary(input: String, dictionary: List<String>): Pair<String, List<String>> {
        val entries = dictionary.map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ITALIAN) }
            .sortedByDescending { it.length }
        if (entries.isEmpty()) return input to emptyList()
        var text = input
        val saved = ArrayList<String>(entries.size)
        for (entry in entries) {
            val pattern = entry.split(MULTI_SPACE).filter { it.isNotEmpty() }
                .joinToString("\\s+") { Regex.escape(it) }
            if (pattern.isEmpty()) continue
            val regex = Regex("(?i)(?<![\\p{L}\\p{N}])$pattern(?![\\p{L}\\p{N}])")
            val token = tokenFor(saved.size)
            var found = false
            text = regex.replace(text) { _ ->
                found = true
                token
            }
            if (found) saved.add(entry)
        }
        return text to saved
    }

    private fun restoreDictionary(text: String, saved: List<String>): String {
        if (saved.isEmpty()) return text
        var out = text
        for ((i, entry) in saved.withIndex()) {
            val regex = Regex("(?i)" + Regex.escape(tokenFor(i)))
            out = regex.replace(out) { m ->
                val lowerFirst = m.value.firstOrNull()?.isLowerCase() == true
                if (lowerFirst && entry.first().isUpperCase() && entry.any { it.isLowerCase() }) {
                    entry.replaceFirstChar { it.lowercaseChar() }
                } else {
                    entry
                }
            }
        }
        return out
    }

    private fun applyRewrites(input: String): String {
        var text = input
        var guard = 0
        while (guard++ < 30) {
            val repair = nextRepair(text)
            val contrast = nextContrast(text)
            val next = when {
                repair == null && contrast == null -> break
                contrast != null && (repair == null || contrast.first <= repair.first) -> contrast.second
                else -> repair!!.second
            }
            if (next == text) break
            text = next
        }
        return text
    }

    private fun nextRepair(text: String): Pair<Int, String>? {
        var from = 0
        while (from < text.length) {
            val m = REPAIR.find(text, from) ?: return null
            val rewritten = tryRepair(text, m)
            if (rewritten != null) return m.range.first to rewritten
            from = m.range.first + 1
        }
        return null
    }

    private fun nextContrast(text: String): Pair<Int, String>? {
        var from = 0
        while (from < text.length) {
            val m = CONTRAST.find(text, from) ?: return null
            val rewritten = tryContrast(text, m)
            if (rewritten != null) return m.range.first to rewritten
            from = m.range.first + 1
        }
        return null
    }

    private fun tryContrast(text: String, m: MatchResult): String? {
        val xWords = m.groupValues[1].lowercase(Locale.ITALIAN).split(MULTI_SPACE)
        if (xWords.isEmpty() || xWords.size > 4) return null
        for ((i, w) in xWords.withIndex()) {
            if (w in X_BAD || w in PURE_VERBS || looksLikeVerb(w)) return null
            if (i == 0 && w in VERBS) return null
        }
        if (xWords.size > 1 && !isCombinable(xWords[0]) && xWords[0] !in X_STARTERS) return null
        val after = text.substring(m.range.last + 1)
        val head = HEAD_WORD.find(after) ?: return null
        if (head.groupValues[1].lowercase(Locale.ITALIAN) in Y_BAD) return null
        val left = text.substring(0, m.range.first)
        var right = after
        val leftTrim = left.trimEnd()
        if ((leftTrim.isEmpty() || leftTrim.last() in ".!?…\n") && right[0].isLowerCase()) {
            right = right[0].uppercaseChar() + right.substring(1)
        }
        return left + right
    }

    private val VERB_ENDINGS = listOf(
        "are", "ere", "ire", "erò", "erai", "erà", "eremo", "erete", "eranno", "irò", "irai", "irà",
        "iremo", "irete", "iranno", "avo", "avi", "ava", "avamo", "avate", "avano", "evi", "eva", "evamo",
        "evate", "evano", "ivo", "iva", "ivamo", "ivate", "ivano", "isco", "isce", "iscono",
    )

    // Parole della correzione fino alla prima punteggiatura (o al massimo tre).
    private fun phraseTokens(after: String): List<String> {
        val out = ArrayList<String>(3)
        var prevEnd = 0
        for (m in WORD_TOKEN.findAll(after)) {
            if (out.isNotEmpty()) {
                val gap = after.substring(prevEnd, m.range.first)
                if (gap.any { it == ',' || it == ';' || it == ':' || it == '.' || it == '!' || it == '?' || it == '…' || it == '\n' }) break
            }
            out.add(m.value.lowercase(Locale.ITALIAN))
            prevEnd = m.range.last + 1
            if (out.size == 3) break
        }
        return out
    }

    private fun adjustDeterminerInLeft(left: String, gender: Char, nextWordLower: String): String {
        if (left.isEmpty()) return left
        val prev = SECOND_WORD.find("$left ") ?: return left
        val prevRaw = prev.groupValues[1]
        val prevLower = prevRaw.lowercase(Locale.ITALIAN)
        val newDet = if (gender == 'f') TO_FEM[prevLower] else TO_MASC[prevLower]
        if (newDet == null || newDet == prevLower) return left
        val form = elideIfNeeded(newDet, nextWordLower)
        val cased = if (prevRaw.first().isUpperCase()) form.replaceFirstChar { it.uppercaseChar() } else form
        return left.substring(0, left.length - prevRaw.length) + cased
    }

    private fun adjustedTimeModifier(modifier: String, gender: Char): String = when (modifier) {
        "prossimo", "prossima" -> if (gender == 'f') "prossima" else "prossimo"
        "scorso", "scorsa" -> if (gender == 'f') "scorsa" else "scorso"
        else -> modifier
    }

    private fun bareWord(word: String): String =
        ELIDED_TOKEN.find(word)?.groupValues?.get(2) ?: word

    private fun isDeterminer(wordLower: String): Boolean =
        wordLower in ARTICLES || wordLower in DEMONSTRATIVES || wordLower in POSSESSIVES ||
            ELIDED_TOKEN.find(wordLower)?.groupValues?.get(1)?.lowercase(Locale.ITALIAN) in setOf("l", "quest", "quell", "un")

    private fun isCombinable(wordLower: String): Boolean =
        wordLower in COMBINABLE ||
            (ELIDED_TOKEN.find(wordLower)?.groupValues?.get(1)?.lowercase(Locale.ITALIAN) in ELIDED_COMBINABLE)

    private fun isNumberWord(word: String): Boolean {
        val w = bareWord(word)
        return (w.isNotEmpty() && w.all { it.isDigit() }) || w in NUMBERS
    }

    private fun looksLikeVerb(word: String): Boolean {
        val w = bareWord(word)
        return w.length >= 5 && VERB_ENDINGS.any { w.endsWith(it) }
    }

    private fun genderOf(word: String): Char {
        val w = bareWord(word)
        if (w in FEMININE) return 'f'
        if (w in MASC_A_EXCEPTIONS) return 'm'
        if (w.endsWith("ione") || w.endsWith("zone") || w.endsWith("tà") || w.endsWith("tù") ||
            w.endsWith("udine") || w.endsWith("essa") || w.endsWith("trice") || w.endsWith("rice") ||
            w.endsWith("aggine") || w.endsWith("izia")
        ) return 'f'
        if (w.endsWith("a")) return 'f'
        return 'm'
    }

    private fun startsWithVowel(word: String): Boolean {
        val c = word.firstOrNull() ?: return false
        return c in "aeiouàèéìòùh"
    }

    private fun needsLo(word: String): Boolean {
        if (word.startsWith("z") || word.startsWith("gn") || word.startsWith("ps") || word.startsWith("pn") ||
            word.startsWith("x") || word.startsWith("y")
        ) return true
        return word.startsWith("s") && word.length > 1 && !startsWithVowel(word.substring(1))
    }

    private fun elideIfNeeded(det: String, nextWord: String): String =
        if (ELIDABLE.containsKey(det) && startsWithVowel(nextWord)) ELIDABLE.getValue(det) else det

    private fun elidedPrefix(prefix: String, gender: Char, nextWord: String, cap: Boolean): String {
        val vowel = startsWithVowel(nextWord)
        val fem = gender == 'f'
        val base = when (prefix) {
            "quest" -> if (vowel) "quest'" else if (fem) "questa " else "questo "
            "quell" -> if (vowel) "quell'" else if (fem) "quella " else "quello "
            "un" -> if (fem) (if (vowel) "un'" else "una ") else "un "
            "l" -> when {
                vowel -> "l'"
                fem -> "la "
                needsLo(nextWord) -> "lo "
                else -> "il "
            }
            "all", "dall", "dell", "nell", "sull", "coll" -> {
                val fullFem = when (prefix) {
                    "all" -> "alla "
                    "dall" -> "dalla "
                    "dell" -> "della "
                    "nell" -> "nella "
                    "sull" -> "sulla "
                    else -> "colla "
                }
                val fullLo = when (prefix) {
                    "all" -> "allo "
                    "dall" -> "dallo "
                    "dell" -> "dello "
                    "nell" -> "nello "
                    "sull" -> "sullo "
                    else -> "collo "
                }
                val fullMasc = when (prefix) {
                    "all" -> "al "
                    "dall" -> "dal "
                    "dell" -> "del "
                    "nell" -> "nel "
                    "sull" -> "sul "
                    else -> "col "
                }
                when {
                    vowel -> "$prefix'"
                    fem -> fullFem
                    needsLo(nextWord) -> fullLo
                    else -> fullMasc
                }
            }
            else -> ""
        }
        if (base.isEmpty()) return base
        return if (cap) base.replaceFirstChar { it.uppercaseChar() } else base
    }

    private fun joinRewrite(leftIn: String, rightIn: String, trailing: String, crossesSentence: Boolean): String {
        var left = leftIn
        var right = rightIn
        val endsSentence = crossesSentence || trailing.any { it == '.' || it == '!' || it == '?' || it == '…' }
        if (left.isNotEmpty() && right.isNotEmpty() && endsSentence) {
            val first = right[0]
            if (first.isUpperCase() && (right.length == 1 || !right[1].isUpperCase())) {
                right = first.lowercaseChar() + right.substring(1)
            }
        }
        return when {
            left.isEmpty() -> right
            right.isEmpty() -> left
            left.endsWith("'") || left.endsWith("’") -> left + right
            else -> "$left $right"
        }
    }

    private fun tryRepair(text: String, m: MatchResult): String? {
        val prefix = m.groupValues[1]
        val marker = m.groupValues[2]
        val trailing = m.groupValues[3]

        val atomMatches = ATOM.findAll(marker).toList()
        if (atomMatches.isEmpty()) return null
        val atoms = atomMatches.map { a -> a.value.replace(MULTI_SPACE, " ").trim().lowercase(Locale.ITALIAN) }

        for (i in atoms.indices) {
            if (atoms[i] !in COMMA_REQUIRED) continue
            val sepBefore = if (i == 0) {
                prefix
            } else {
                marker.substring(atomMatches[i - 1].range.last + 1, atomMatches[i].range.first)
            }
            val ok = sepBefore.indexOf(',') >= 0 || (i > 0 && atoms[i - 1] in PREV_BEFORE_CAREFUL)
            if (!ok) return null
        }
        val softOnly = atoms.all { it in SOFT_ATOMS }
        val onlyNo = atoms.all { it == "no" }

        val before = text.substring(0, m.range.first)
        val last = TAIL_WORD.find(before) ?: return null
        val lastWord = last.groupValues[1]
        val lastStart = last.range.first
        val lastLower = lastWord.lowercase(Locale.ITALIAN)
        val between = before.substring(last.range.last + 1)
        val crossesSentence = between.any { it == '.' || it == '!' || it == '?' || it == '…' || it == '\n' }
        if (crossesSentence && trailing.none { it == ',' || it == '.' || it == '!' || it == '?' || it == '…' }) return null
        if (onlyNo && lastLower in NO_PREV_BAD) return null

        val after = text.substring(m.range.last + 1)
        val head = HEAD_WORD.find(after) ?: return null
        val firstRaw = head.groupValues[1]
        val firstLower = firstRaw.lowercase(Locale.ITALIAN)
        val nextWords = phraseTokens(after)
        if (nextWords.isEmpty()) return null
        if (firstLower in FIRST_BAD) return null
        if (nextWords.size >= 2) {
            if ("$firstLower ${nextWords[1]}" in BAD_PHRASES) return null
            if (firstLower in CLITICS && nextWords[1] in VERBS) return null
        }
        if (firstLower in VERBS || looksLikeVerb(firstLower)) return null
        for (i in 1 until nextWords.size) {
            val w = nextWords[i]
            if (w in INNER_BAD || w in PURE_VERBS || looksLikeVerb(w)) return null
        }

        val beforeCut = before.substring(0, lastStart)
        val second = SECOND_WORD.find(beforeCut)
        val w2Raw = second?.groupValues?.get(1)
        val w2 = w2Raw?.lowercase(Locale.ITALIAN) ?: ""
        val adjacentSecond = second != null && w2Raw != null && second.groupValues[2].isNotEmpty()

        // "anzi" dopo "non + verbo" spesso rafforza ("Non è bello, anzi bruttissimo"): non toccare.
        if (softOnly && second != null) {
            val beforeSecond = beforeCut.substring(0, second.range.first)
            val w3 = TAIL_WORD.find(beforeSecond)?.groupValues?.get(1)?.lowercase(Locale.ITALIAN)
            if ((w3 == "non" || w3 == "né" || w3 == "ne") && (w2 in VERBS || w2 in PURE_VERBS)) return null
        }

        var cutStart = lastStart
        var paired = false

        if (adjacentSecond) {
            if (isCombinable(w2) && isCombinable(firstLower)) {
                cutStart = second!!.range.first
                paired = true
            } else if (w2 in TIME_NOUNS && lastLower in TIME_MODIFIERS) {
                val tokens = WORD_TOKEN.findAll(after).toList()
                var nounIdx = 0
                while (nounIdx < nextWords.size - 1 && nounIdx < 2 && isCombinable(nextWords[nounIdx])) nounIdx++
                val corrNoun = nextWords.getOrNull(nounIdx)
                if (corrNoun != null && corrNoun in TIME_NOUNS && nounIdx < tokens.size) {
                    val gender = genderOf(corrNoun)
                    val hasLeading = nounIdx > 0
                    val hasMod = nextWords.getOrNull(nounIdx + 1) in TIME_MODIFIERS
                    val nounTok = tokens[nounIdx]
                    val right = if (hasMod) {
                        after
                    } else {
                        val core = after.substring(0, nounTok.range.last + 1)
                        val rest = after.substring(nounTok.range.last + 1)
                        core + " " + adjustedTimeModifier(lastLower, gender) + rest
                    }
                    var cut = second!!.range.first
                    if (hasLeading) {
                        val prevW2 = SECOND_WORD.find(text.substring(0, cut))
                        val prevLower = prevW2?.groupValues?.get(1)?.lowercase(Locale.ITALIAN)
                        if (prevW2 != null && prevLower != null && isDeterminer(prevLower)) cut = prevW2.range.first
                    }
                    val nonM = NON_BEFORE.find(text.substring(0, cut))
                    if (nonM != null) cut = nonM.range.first
                    var left = text.substring(0, cut).trimEnd(' ')
                    if (!hasLeading) left = adjustDeterminerInLeft(left, gender, corrNoun)
                    return joinRewrite(left, right, trailing, crossesSentence)
                }
            } else if (isNumberWord(firstLower) && isNumberWord(w2) && !isNumberWord(lastLower) &&
                WORD_TOKEN.findAll(after).count() == 1
            ) {
                // "Costa dieci euro, anzi venti." -> "Costa venti euro."
                val left = text.substring(0, second!!.range.first).trimEnd(' ')
                val leftover = text.substring(lastStart, m.range.first).trimEnd(' ', ',', ';', ':')
                val rest = after.substring(head.range.last + 1)
                return joinRewrite(left, firstRaw + " " + leftover + rest, trailing, crossesSentence)
            }
        }

        // "non a Roma, anzi a Milano" -> "a Milano": togli anche il "non" davanti alla parola sostituita.
        val nonTail = NON_BEFORE.find(text.substring(0, cutStart))
        if (nonTail != null) cutStart = nonTail.range.first

        var left = text.substring(0, cutStart).trimEnd(' ')
        var right = after
        var restored = false

        // "l'appuntamento, no, riunione" -> "la riunione"; "quest'anno, no, estate" -> "quest'estate".
        if (!paired && cutStart <= lastStart && !isCombinable(firstLower)) {
            val elided = ELIDED_TOKEN.find(lastWord)
            if (elided != null) {
                val pref = elidedPrefix(
                    elided.groupValues[1].lowercase(Locale.ITALIAN),
                    genderOf(firstLower),
                    bareWord(firstLower),
                    lastWord.first().isUpperCase(),
                )
                if (pref.isNotEmpty()) {
                    right = pref + right
                    restored = true
                }
            }
        }

        // "questo sabato, no, domenica" -> "questa domenica"; "la domenica, no, sabato" -> "il sabato".
        if (!paired && !restored && adjacentSecond && !isCombinable(firstLower) && cutStart == lastStart) {
            val newDet = if (genderOf(firstLower) == 'f') TO_FEM[w2] else TO_MASC[w2]
            if (newDet != null && newDet != w2) {
                val form = elideIfNeeded(newDet, bareWord(firstLower))
                val w2Text = w2Raw ?: ""
                val cased = if (w2Text.first().isUpperCase()) {
                    form.replaceFirstChar { it.uppercaseChar() }
                } else {
                    form
                }
                left = left.substring(0, left.length - w2Text.length) + cased
            }
        }

        return joinRewrite(left, right, trailing, crossesSentence)
    }

    private fun collapseStutters(input: String): String {
        val words = input.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return input
        val out = ArrayList<String>(words.size)
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val key = w.lowercase(Locale.ITALIAN).trim('.', ',', ';', ':', '!', '?')
            if (key.isNotEmpty() && key.all { it.isLetter() }) {
                var count = 1
                while (i + count < words.size &&
                    words[i + count].lowercase(Locale.ITALIAN).trim('.', ',', ';', ':', '!', '?') == key
                ) {
                    count++
                }
                if (count >= 3) {
                    out.add(w)
                    i += count
                    continue
                }
            }
            out.add(w)
            i++
        }
        return out.joinToString(" ")
    }

    private fun normalizePunctuation(input: String): String {
        var t = input.replace(Regex("[\\t ]+"), " ")
        t = t.replace(Regex(" *\\n *"), "\n")
        t = t.replace(Regex("\\n{3,}"), "\n\n")
        t = t.trim()
        t = t.replace(Regex("[ \\t]+([,.;:!?])"), "$1")
        t = t.replace(Regex(",+\\s*,+"), ",")
        t = t.replace(Regex(",\\s*([.!?])"), "$1")
        t = t.replace(Regex("([,;:!?])(?=[\\p{L}\\p{N}])"), "$1 ")
        t = t.replace(Regex("\\.(?=[\\p{L}])"), ". ")
        t = t.replace(Regex("^[\\s,;:]+"), "")
        t = Regex("(^|[.!?\\n]\\s*)(\\p{Ll})").replace(t) { m ->
            m.groupValues[1] + m.groupValues[2].uppercase(Locale.ITALIAN)
        }
        return t.trim()
    }
}
