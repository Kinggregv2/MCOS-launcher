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
import java.util.ArrayList;
import java.util.List;

/**
 * What updating one modpack would do.
 */
public class UpdatePlan {
    public static class FileUpdate {
        public final ContentItem item;
        public final ModrinthFileVersion version;

        public FileUpdate(ContentItem item, ModrinthFileVersion version) {
            this.item = item;
            this.version = version;
        }
    }

    public final String instanceName;
    public final Path instanceDir;
    public final String currentMinecraftVersion;
    /** The Minecraft version to update to; the same as the current one if only files change. */
    public String targetMinecraftVersion;
    public final List<FileUpdate> updates = new ArrayList<>();
    /** New mods to add (Multi Keybinds and the mods it, or an updated mod, needs). */
    public final List<ModrinthFileVersion> additions = new ArrayList<>();
    /** Why the modpack can't move to a newer Minecraft version, if it can't. */
    public final List<String> blockers = new ArrayList<>();

    public UpdatePlan(String instanceName, Path instanceDir, String currentMinecraftVersion) {
        this.instanceName = instanceName;
        this.instanceDir = instanceDir;
        this.currentMinecraftVersion = currentMinecraftVersion;
        this.targetMinecraftVersion = currentMinecraftVersion;
    }

    public boolean changesMinecraftVersion() {
        return !targetMinecraftVersion.equals(currentMinecraftVersion);
    }

    public boolean hasUpdates() {
        return changesMinecraftVersion() || !updates.isEmpty() || !additions.isEmpty();
    }

    public String describe() {
        StringBuilder sb = new StringBuilder(instanceName).append(": ");
        if (changesMinecraftVersion()) {
            sb.append("Minecraft ").append(currentMinecraftVersion).append(" -> ").append(targetMinecraftVersion)
                    .append(", ");
        }
        sb.append(updates.size()).append(updates.size() == 1 ? " file to update" : " files to update");
        if (!additions.isEmpty()) {
            sb.append(", ").append(additions.size()).append(additions.size() == 1 ? " mod to add" : " mods to add");
        }
        return sb.toString();
    }
}
