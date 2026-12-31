package org.airsonic.player.util;

import org.jdom2.input.SAXBuilder;

public class XMLUtil {

    public static SAXBuilder createSAXBuilder() {
        SAXBuilder builder = new SAXBuilder();
        builder.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        builder.setFeature("http://xml.org/sax/features/external-general-entities", false);
        builder.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        // The JDK allows 100,000 characters from entities, and counts escaped ones such as &amp; too, which the feeds of
        // large podcasts exceed. The limits guard against entities that expand to huge texts, but without a doctype,
        // which is refused above, a document can't declare any. 0 means no limit.
        builder.setProperty("jdk.xml.maxGeneralEntitySizeLimit", "0");
        builder.setProperty("jdk.xml.totalEntitySizeLimit", "0");
        return builder;
    }
}
