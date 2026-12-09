package app.amoenus.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleFromPathTest {
    @Test fun filmMitJahrImOrdner() = assertEquals("Dune Part Two" to 2024, titleFromPath("Dune Part Two (2024)/Dune.Part.Two.mkv"))
    @Test fun filmMitZahlImNamen() = assertEquals("1917" to 2019, titleFromPath("HD Filme 1/1917 (2019)/1917.mkv"))
    @Test fun serie() = assertEquals("1670" to null, titleFromPath("1670/1670.S01E01.Die.Versammlung.GERMAN.mkv"))
    @Test fun serieNurFolge() = assertEquals("Dark" to null, titleFromPath("Dark/Staffel 2/S02E04.mkv"))
    @Test fun dateiMitJahr() = assertEquals("2 Fast 2 Furious" to 2003, titleFromPath("Filme/2.Fast.2.Furious.2003.German.1080p.mkv"))
    @Test fun dateiOhneJahr() = assertEquals("Heat" to null, titleFromPath("Heat.German.1080p.BluRay.x264.mkv"))
}
