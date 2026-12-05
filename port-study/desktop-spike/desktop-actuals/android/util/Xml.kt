package android.util

import org.xmlpull.v1.XmlPullParser

/** Desktop stand-in: Android's built-in pull parser is KXml2, which is on Maven Central. */
object Xml {
    fun newPullParser(): XmlPullParser = org.kxml2.io.KXmlParser()
}
