package com.origami.files.data.ipa

import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** Accept Apple's plist DOCTYPE without loading its DTD or expanding custom entities. */
internal fun readXmlPlist(xml: String): Map<String, Any?> {
    require("<!ENTITY" !in xml)
    val reader = PlistHandler()
    SAXParserFactory.newInstance().newSAXParser().parse(InputSource(StringReader(xml)), reader)
    return requireNotNull(reader.root)
}

private class PlistHandler : DefaultHandler() {
    private class Element(val name: String) {
        val values = mutableListOf<Any>()
    }

    private val stack = mutableListOf<Element>()
    private val text = StringBuilder()
    private var nodes = 0
    var root: Map<String, Any?>? = null

    override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
        require(stack.size < 32 && ++nodes <= 32_768)
        val parent = stack.lastOrNull()
        when (parent?.name) {
            null -> require(qName == "plist")
            "plist" -> require(qName == "dict" && parent.values.isEmpty())
            "dict" -> require((qName == "key") == (parent.values.size % 2 == 0))
            "array" -> require(qName != "key")
            else -> error("Invalid plist element")
        }
        stack.add(Element(qName))
        text.clear()
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        text.append(ch, start, length)
    }

    override fun endElement(uri: String?, localName: String?, qName: String) {
        val children = stack.removeAt(stack.lastIndex).values
        val value: Any = when (qName) {
            "plist" -> {
                @Suppress("UNCHECKED_CAST")
                root = children.single() as Map<String, Any?>
                return
            }
            "dict" -> buildMap {
                require(children.size % 2 == 0)
                for (i in children.indices step 2) {
                    require(put(children[i] as String, children[i + 1]) == null)
                }
            }
            "array" -> children
            "true" -> true
            "false" -> false
            "key", "string", "integer", "real", "date", "data" -> text.toString()
            else -> error("Unsupported plist value")
        }
        stack.last().values.add(value)
    }
}
