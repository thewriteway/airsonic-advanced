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

  Forked from https://github.com/4thline/cling version 2.0.1, then
  modified to run with jupnp.

   Copyright (C) 2013 4th Line GmbH, Switzerland
 */
package org.airsonic.player.service.upnp.apache;

import org.apache.http.ContentTooLongException;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.HttpMessage;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts from/to Apache HTTP Components header format, and reads message bodies.
 *
 * @author Christian Bauer
 */
public class HeaderUtil {

    private HeaderUtil() {
    }

    public static void add(HttpMessage httpMessage, Map<String, List<String>> headers) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            for (String value : entry.getValue()) {
                httpMessage.addHeader(entry.getKey(), value);
            }
        }
    }

    public static Map<String, List<String>> get(HttpMessage httpMessage) {
        Map<String, List<String>> headers = new HashMap<>();
        for (Header header : httpMessage.getAllHeaders()) {
            if (! headers.containsKey(header.getName())) {
                List<String> headerList = new ArrayList<>();
                headers.put(header.getName(), headerList);
            }
            headers.get(header.getName()).add(header.getValue());
        }
        return headers;
    }

    /**
     * Reads the body of a message sent by another device, without buffering more than the given number of bytes.
     *
     * @return The body, empty if the entity has no content.
     * @throws ContentTooLongException If the body is longer than <code>maxBytes</code>. The rest of it is left
     *                                 unread, so the caller has to close the connection.
     */
    static byte[] readBody(HttpEntity entity, int maxBytes) throws IOException {
        if (entity.getContentLength() > maxBytes) {
            throw new ContentTooLongException("HTTP body of " + entity.getContentLength() + " bytes exceeds " + maxBytes);
        }
        InputStream content = entity.getContent();
        if (content == null) {
            return new byte[0];
        }
        // The length is unknown for chunked bodies. The stream is not closed when the limit is exceeded, because
        // that would read the remaining body.
        byte[] data = content.readNBytes(maxBytes + 1);
        if (data.length > maxBytes) {
            throw new ContentTooLongException("HTTP body exceeds " + maxBytes + " bytes");
        }
        content.close();
        return data;
    }

}
