// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

/**
 * Genres kommen vom Plex-Server in dessen Metadaten-Sprache (hier Deutsch). Für die übrigen App-Sprachen
 * werden die üblichen Plex-Genres übersetzt; unbekannte bleiben, wie der Server sie liefert.
 * Reihenfolge: en, pl, it, fr, es (wie in I18n).
 */
object GenreNames {
    private val ORDER = listOf("en", "pl", "it", "fr", "es")
    private fun g(en: String, pl: String, it: String, fr: String, es: String) = arrayOf(en, pl, it, fr, es)

    private val T: Map<String, Array<String>> = mapOf(
        "action" to g("Action", "Akcja", "Azione", "Action", "Acción"),
        "abenteuer" to g("Adventure", "Przygodowy", "Avventura", "Aventure", "Aventura"),
        "animation" to g("Animation", "Animacja", "Animazione", "Animation", "Animación"),
        "anime" to g("Anime", "Anime", "Anime", "Anime", "Anime"),
        "biografie" to g("Biography", "Biograficzny", "Biografico", "Biographie", "Biografía"),
        "dokumentarfilm" to g("Documentary", "Dokumentalny", "Documentario", "Documentaire", "Documental"),
        "dokumentation" to g("Documentary", "Dokumentalny", "Documentario", "Documentaire", "Documental"),
        "drama" to g("Drama", "Dramat", "Drammatico", "Drame", "Drama"),
        "familie" to g("Family", "Familijny", "Famiglia", "Familial", "Familia"),
        "fantasy" to g("Fantasy", "Fantasy", "Fantasy", "Fantastique", "Fantasía"),
        "film-noir" to g("Film-Noir", "Film noir", "Noir", "Film noir", "Cine negro"),
        "geschichte" to g("History", "Historyczny", "Storico", "Histoire", "Historia"),
        "historie" to g("History", "Historyczny", "Storico", "Histoire", "Historia"),
        "horror" to g("Horror", "Horror", "Horror", "Horreur", "Terror"),
        "kinder" to g("Children", "Dla dzieci", "Bambini", "Enfants", "Infantil"),
        "komödie" to g("Comedy", "Komedia", "Commedia", "Comédie", "Comedia"),
        "kriegsfilm" to g("War", "Wojenny", "Guerra", "Guerre", "Bélica"),
        "krieg" to g("War", "Wojenny", "Guerra", "Guerre", "Bélica"),
        "krieg & politik" to g("War & Politics", "Wojna i polityka", "Guerra e politica", "Guerre et politique", "Bélica y política"),
        "krimi" to g("Crime", "Kryminał", "Crimine", "Policier", "Crimen"),
        "kurzfilm" to g("Short", "Krótkometrażowy", "Cortometraggio", "Court métrage", "Cortometraje"),
        "liebesfilm" to g("Romance", "Romans", "Romantico", "Romance", "Romance"),
        "romantik" to g("Romance", "Romans", "Romantico", "Romance", "Romance"),
        "musik" to g("Music", "Muzyczny", "Musica", "Musique", "Música"),
        "musical" to g("Musical", "Musical", "Musical", "Comédie musicale", "Musical"),
        "mystery" to g("Mystery", "Tajemnica", "Mistero", "Mystère", "Misterio"),
        "reality" to g("Reality", "Reality show", "Reality", "Téléréalité", "Telerrealidad"),
        "science fiction" to g("Science Fiction", "Science fiction", "Fantascienza", "Science-fiction", "Ciencia ficción"),
        "sci-fi & fantasy" to g("Sci-Fi & Fantasy", "Sci-fi i fantasy", "Fantascienza e fantasy", "Science-fiction et fantastique", "Ciencia ficción y fantasía"),
        "seifenoper" to g("Soap", "Telenowela", "Soap opera", "Feuilleton", "Telenovela"),
        "sport" to g("Sport", "Sportowy", "Sport", "Sport", "Deporte"),
        "talkshow" to g("Talk Show", "Talk-show", "Talk show", "Talk-show", "Programa de entrevistas"),
        "thriller" to g("Thriller", "Thriller", "Thriller", "Thriller", "Suspense"),
        "tv-film" to g("TV Movie", "Film telewizyjny", "Film TV", "Téléfilm", "Película de TV"),
        "western" to g("Western", "Western", "Western", "Western", "Western"),
        "zeichentrick" to g("Animation", "Animacja", "Animazione", "Animation", "Animación"),
        "erotik" to g("Erotic", "Erotyczny", "Erotico", "Érotique", "Erótico"),
        "eastern" to g("Eastern", "Eastern", "Eastern", "Eastern", "Eastern"),
        "martial arts" to g("Martial Arts", "Sztuki walki", "Arti marziali", "Arts martiaux", "Artes marciales"),
        "news" to g("News", "Wiadomości", "Notizie", "Actualités", "Noticias"),
    )

    /** Genre in der App-Sprache (Deutsch und Unbekanntes bleiben, wie sie sind). */
    fun of(name: String): String {
        val lang = I18n.lang
        if (lang == "de") return name
        val i = ORDER.indexOf(lang).takeIf { it >= 0 } ?: return name
        return T[name.trim().lowercase()]?.get(i) ?: name
    }
}
