/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2013-2022 ATLauncher
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.atlauncher.modpackupdates;

import java.nio.file.Path;

/**
 * One file in a modpack: a mod, resource pack or shader pack.
 */
public class ContentItem {
    /** The type as saved in instance.json: mods, resourcepack, shaderpack... */
    public final String type;
    public final String file;
    public final boolean disabled;
    /** Where the file is on disk. */
    public final Path path;
    /** SHA-1 of the file, or null if it's missing. */
    public final String sha1;
    /** MC OS: the github.com/MCOperatingSystem repository the mod was installed from, or null. */
    public String mcosRepo;

    public ContentItem(String type, String file, boolean disabled, Path path, String sha1) {
        this.type = type;
        this.file = file;
        this.disabled = disabled;
        this.path = path;
        this.sha1 = sha1;
    }

    @Override
    public String toString() {
        return file;
    }
}
