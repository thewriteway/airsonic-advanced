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

 Copyright 2026 (C) Airsonic Authors
 */
package org.airsonic.player.controller;

import java.io.Serializable;
import java.util.ArrayList;

/**
 * The music in the last upload of a session, which can be shared until the next one.
 *
 * @param id    Identifies the upload, so that the page of an earlier upload doesn't share the files of a later one.
 * @param files The full paths of the files.
 */
record RecentUpload(String id, ArrayList<String> files) implements Serializable {

    static final String SESSION_ATTRIBUTE = "recentUpload";
}
