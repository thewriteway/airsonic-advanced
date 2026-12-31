/*
 This file is part of Airsonic.

 Airsonic is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 Airsonic is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.

 You should have received a copy of the GNU General Public License
 along with Airsonic.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.airsonic.player.util;

import org.jdom2.Document;
import org.jdom2.input.JDOMParseException;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class XMLUtilTest {

    /** Feeds of podcasts with thousands of episodes have more escaped characters than the JDK allows by default. */
    @Test
    void readsDocumentsWithManyEscapedCharacters() throws Exception {
        String xml = "<rss>" + "&lt;p&gt; &amp;".repeat(100_000) + "</rss>";

        Document document = XMLUtil.createSAXBuilder().build(new StringReader(xml));

        assertEquals("<p> &".repeat(100_000), document.getRootElement().getText());
    }

    /** Reading without entity limits is only safe as long as documents can't declare entities. */
    @Test
    void refusesDocumentsThatDeclareEntities() {
        String xml = "<!DOCTYPE rss [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;\">]><rss>&b;</rss>";

        assertThrows(JDOMParseException.class, () -> XMLUtil.createSAXBuilder().build(new StringReader(xml)));
    }
}
