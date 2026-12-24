package dev.nimex.omniplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Ni la sesión, ni la base de datos, ni la música pasan a otro móvil (copia en la nube ni traspaso directo). */
class BackupRulesTest {
    private val ns = "http://schemas.android.com/apk/res/android"
    private val domains = listOf("root", "file", "database", "sharedpref", "external")

    private fun parse(path: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File(path)).documentElement

    private fun application(): Element =
        parse("src/main/AndroidManifest.xml").getElementsByTagName("application").item(0) as Element

    private fun excluded(section: Element): Set<String> {
        val out = mutableSetOf<String>()
        val nodes = section.getElementsByTagName("exclude")
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            if (e.getAttribute("path") == ".") out += e.getAttribute("domain")
        }
        assertEquals("no se incluye nada", 0, section.getElementsByTagName("include").length)
        return out
    }

    @Test fun sinCopiaNiTraspasoDeDatos() {
        val app = application()
        assertEquals("false", app.getAttributeNS(ns, "allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(ns, "dataExtractionRules"))
        assertEquals("@xml/backup_rules", app.getAttributeNS(ns, "fullBackupContent"))

        val rules = parse("src/main/res/xml/data_extraction_rules.xml")
        for (tag in listOf("cloud-backup", "device-transfer")) {
            val section = rules.getElementsByTagName(tag).item(0) as Element?
            assertTrue("falta <$tag>", section != null)
            assertTrue("<$tag> deja pasar algo", excluded(section!!).containsAll(domains))
        }
        assertTrue(excluded(parse("src/main/res/xml/backup_rules.xml")).containsAll(domains))
    }
}
